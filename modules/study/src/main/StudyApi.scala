package lila.study

import scala.concurrent.duration._

import akka.stream.scaladsl._

import shogi.format.Glyph
import shogi.format.Tags
import shogi.format.usi.Usi

import lila.chat.Chat
import lila.chat.ChatApi
import lila.common.Bus
import lila.common.Centis
import lila.hub.actorApi.study.RemoveStudies
import lila.hub.actorApi.study.RemoveStudy
import lila.hub.actorApi.timeline.Propagate
import lila.hub.actorApi.timeline.StudyCreate
import lila.hub.actorApi.timeline.StudyLike
import lila.socket.Socket.Sri
import lila.study.actorApi.Who
import lila.tree.Node.Comment
import lila.tree.Node.Gamebook
import lila.tree.Node.Shapes
import lila.user.User

final class StudyApi(
    studyRepo: StudyRepo,
    chapterRepo: ChapterRepo,
    sequencer: StudySequencer,
    studyMaker: StudyMaker,
    chapterMaker: ChapterMaker,
    inviter: StudyInvite,
    topicApi: StudyTopicApi,
    lightUserApi: lila.user.LightUserApi,
    scheduler: akka.actor.Scheduler,
    chatApi: ChatApi,
    timeline: lila.hub.actors.Timeline,
    serverEvalRequester: ServerEval.Requester,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    mat: akka.stream.Materializer,
) {

  import sequencer._

  def byId = studyRepo byId _

  def byIds = studyRepo byOrderedIds _

  def publicIdNames = studyRepo publicIdNames _

  def publicByIds(ids: Seq[Study.Id]) = byIds(ids) map { _.filter(_.isPublic) }

  def byIdAndOwner(id: Study.Id, owner: User) =
    byId(id) map {
      _.filter(_ isOwner owner.id)
    }

  def isOwner(id: Study.Id, owner: User) = byIdAndOwner(id, owner).map(_.isDefined)

  def byIdWithChapter(id: Study.Id): Fu[Option[Study.WithChapter]] =
    byId(id) flatMap {
      _ ?? { study =>
        chapterRepo byId study.position.chapterId flatMap {
          case None =>
            chapterRepo firstByStudy study.id flatMap {
              case None => fixNoChapter(study)
              case Some(chapter) =>
                val fixed = study withChapter chapter
                studyRepo.resetPosition(fixed) inject
                  Study.WithChapter(fixed, chapter).some
            }
          case Some(chapter) => fuccess(Study.WithChapter(study, chapter).some)
        }
      }
    }

  def byIdWithChapter(id: Study.Id, chapterId: Chapter.Id): Fu[Option[Study.WithChapter]] =
    byId(id) flatMap {
      _ ?? { study =>
        chapterRepo byId chapterId map {
          _.filter(_.studyId == study.id) map { Study.WithChapter(study, _) }
        } orElse byIdWithChapter(id)
      }
    }

  def byIdWithFirstChapter(id: Study.Id): Fu[Option[Study.WithChapter]] =
    byId(id) flatMap {
      _ ?? { study =>
        chapterRepo.firstByStudy(study.id) map {
          _ ?? { Study.WithChapter(study, _).some }
        } orElse byIdWithChapter(id)
      }
    }

  private def fixNoChapter(study: Study): Fu[Option[Study.WithChapter]] =
    sequenceStudy(study.id) { study =>
      chapterRepo existsByStudy study.id flatMap {
        case true => funit
        case _ =>
          chapterMaker.fromSfenOrNotationOrBlank(
            study,
            ChapterMaker.Data(Chapter.Name("Chapter 1")),
            order = 1,
            userId = study.ownerId,
          ) flatMap chapterRepo.insert
      }
    } >> byIdWithFirstChapter(study.id)

  def studyIdOf = chapterRepo.studyIdOf _

  def members(id: Study.Id): Fu[Option[StudyMembers]] = studyRepo membersById id

  def importGame(data: StudyMaker.ImportGame, user: User): Fu[Option[Study]] =
    (data.form.as match {
      case StudyForm.importGame.AsNewStudy =>
        studyMaker(data, user) flatMap { res =>
          studyRepo.insert(res.study) >>
            chapterRepo.bulkInsert(res.chapters) >>-
            indexStudy(res.study) >>-
            scheduleTimeline(res.study.id) >>-
            Bus.publish(actorApi.StartStudy(res.study.id), "startStudy") inject res.study.some
        }
      case StudyForm.importGame.AsChapterOf(studyId) =>
        byId(studyId) flatMap {
          case Some(study) if study.canContribute(user.id) =>
            addChapter(
              studyId = study.id,
              data = data.form.toChapterData,
              sticky = study.settings.sticky,
            )(Who(user.id, Sri(""))) >> byIdWithChapter(studyId) inject study.some
          case _ => fuccess(none)
        } orElse importGame(data.copy(form = data.form.copy(asStr = none)), user)
    })

  def clone(me: User, prev: Study): Fu[Option[Study]] =
    Settings.UserSelection.allows(prev.settings.cloneable, prev, me.id.some) ?? {
      val study1 = prev.cloneFor(me)
      chapterRepo
        .orderedByStudySource(prev.id)
        .map(_ cloneFor study1)
        .mapAsync(4) { c =>
          chapterRepo.insert(c) inject c
        }
        .toMat(Sink.reduce[Chapter] { case (prev, _) => prev })(Keep.right)
        .run()
        .flatMap { (first: Chapter) =>
          val study = study1 rewindTo first
          studyRepo.insert(study) >>-
            indexStudy(study) >>
            chatApi.system(
              Chat.Id(study.id.value),
              s"Cloned from lishogi.org/study/${prev.id}",
              _.Study,
              permanentChat = true,
            ) inject study.some
        }
    }

  // requested: the chapter explicitly asked for, if any
  def resetIfOld(
      study: Study,
      chapters: List[Chapter.Metadata],
      requested: Option[Chapter.Id],
  ): Fu[(Study, Option[Chapter])] =
    chapters.headOption match {
      case Some(c)
          if study.isOld && study.position != c.initialPosition && requested.forall(_ == c.id) =>
        val newStudy = study rewindTo c
        studyRepo.resetPosition(newStudy) zip chapterRepo.byId(c.id) map { case (_, chapter) =>
          newStudy -> chapter
        }
      case _ => fuccess(study -> none)
    }

  private def scheduleTimeline(studyId: Study.Id): Unit =
    scheduler
      .scheduleOnce(1 minute) {
        byId(studyId) foreach {
          _.withFilter(_.isPublic) foreach { study =>
            timeline ! (Propagate(
              StudyCreate(study.ownerId, study.id.value, study.name.value),
            ) toFollowersOf study.ownerId)
          }
        }
      }
      .unit

  def talk(userId: User.ID, studyId: Study.Id, text: String) =
    byId(studyId) foreach {
      _ foreach { study =>
        (study canChat userId) ?? {
          chatApi.write(
            Chat.Id(studyId.value),
            userId = userId,
            text = text,
            source = lila.hub.actorApi.shutup.PublicSource.Study(studyId.value),
            busChan = _.Study,
            permanentChat = true,
          )
        }
      }
    }

  def setPath(studyId: Study.Id, position: Position.Ref)(who: Who): Funit =
    sequenceStudy(studyId) { study =>
      Contribute(who.u, study) {
        chapterRepo.byId(position.chapterId).map {
          _ filter { c =>
            c.root.pathExists(position.path) && study.position.chapterId == c.id
          }
        } flatMap {
          case None => funit >>- sendTo(study.id)(_.reloadSri(who.sri))
          case Some(chapter) if study.position.path != position.path =>
            studyRepo.setPosition(study.id, position) >>
              updateConceal(study, chapter, position) >>-
              sendTo(study.id)(_.setPath(position, who))
          case _ => funit
        }
      }
    }

  def addNode(
      studyId: Study.Id,
      position: Position.Ref,
      usi: Usi,
      opts: MoveOpts,
  )(who: Who) =
    sequenceStudyWithChapter(studyId, position.chapterId) {
      case Study.WithChapter(study, chapter) =>
        Contribute(who.u, study) {
          // played on the parent in the chapter, not on the position sent by the client
          chapter.root
            .nodeAt(position.path)
            .flatMap(AnaUsi.node(_, usi, chapter.setup.variant).toOption) match {
            case None =>
              reloadSriBecauseOf(study, who.sri, chapter.id)
              fufail(s"Invalid addNode $studyId $position $usi")
            case Some(node) =>
              doAddNode(
                study,
                Position(chapter, position.path),
                node withClock opts.clock,
                opts,
              )(who)
          }
        }
    }

  private def doAddNode(
      study: Study,
      position: Position,
      rawNode: Node,
      opts: MoveOpts,
  )(who: Who): Funit = {
    val node         = rawNode.withoutChildren
    def failReload() = reloadSriBecauseOf(study, who.sri, position.chapter.id)
    if (position.chapter.isOverweight) {
      logger.info(s"Overweight chapter ${study.id}/${position.chapter.id}")
      fuccess(failReload())
    } else {
      // a replayed move must not overwrite the stored node, nor change the order of its siblings
      val exists = position.chapter.root.pathExists(position.path + node)
      (if (exists) position.chapter.some
       else position.chapter.addNode(node, position.path)) match {
        case None =>
          failReload()
          fufail(s"Invalid addNode ${study.id} ${position.ref} $node")
        case Some(chapter) =>
          chapter.root.nodeAt(position.path) ?? { parent =>
            val newPosition = position.ref + node
            (!exists ?? chapterRepo.addSubTree(node, parent addChild node, position.path)(
              chapter,
            )) >>
              (opts.sticky ?? studyRepo.setPosition(study.id, newPosition)) >>
              updateConceal(study, chapter, newPosition) >> {
                sendTo(study.id)(
                  _.addNode(
                    position.ref,
                    node,
                    sticky = opts.sticky,
                    who,
                  ),
                )
                // sequenced on its own: waiting for it here would block the study's queue
                if (opts.promoteToMainline && !Path.isMainline(chapter.root, newPosition.path))
                  promote(study.id, newPosition, toMainline = true)(who).unit
                funit
              }
          }
      }
    }
  }

  private def updateConceal(study: Study, chapter: Chapter, position: Position.Ref) =
    chapter.conceal ?? { conceal =>
      chapter.root.lastMainlinePlyOf(position.path).some.filter(_ > conceal) ?? { newConceal =>
        if (newConceal >= chapter.root.lastMainlinePly)
          chapterRepo.removeConceal(chapter.id) >>-
            sendTo(study.id)(_.setConceal(position, none))
        else
          chapterRepo.setConceal(chapter.id, newConceal) >>-
            sendTo(study.id)(_.setConceal(position, newConceal.some))
      }
    }

  def deleteNodeAt(studyId: Study.Id, position: Position.Ref)(who: Who) =
    sequenceStudyWithChapter(studyId, position.chapterId) {
      case Study.WithChapter(study, chapter) =>
        Contribute(who.u, study) {
          chapter.updateRoot { root =>
            root.withChildren(_.deleteNodeAt(position.path))
          } match {
            case Some(newChapter)
                if (chapter.root.gameMainlinePath
                  .fold(true)(gmp => gmp.isOnPathOf(newChapter.root.mainlinePath))) =>
              chapterRepo.update(newChapter) >>-
                sendTo(study.id)(_.deleteNode(position, who)) >>-
                indexStudy(study)
            case _ =>
              fufail(s"Invalid delNode $studyId $position") >>-
                reloadSriBecauseOf(study, who.sri, chapter.id)
          }
        }
    }

  def clearAnnotations(studyId: Study.Id, chapterId: Chapter.Id)(who: Who) =
    sequenceStudyWithChapter(studyId, chapterId) { case Study.WithChapter(study, chapter) =>
      Contribute(who.u, study) {
        chapterRepo.update(chapter.copy(root = chapter.root.clearAnnotations)) >>-
          sendTo(study.id)(_.updateChapter(chapter.id, who)) >>-
          indexStudy(study)
      }
    }

  def unbindFromGame(studyId: Study.Id, chapterId: Chapter.Id)(who: Who) =
    sequenceStudyWithChapter(studyId, chapterId) { case Study.WithChapter(study, chapter) =>
      Contribute(who.u, study) {
        chapterRepo.update(
          chapter.copy(
            root = chapter.root.copy(gameMainline = none),
            serverEval = chapter.serverEval.ifFalse(chapter.usesGameAnalysis),
          ),
        ) >>- sendTo(
          study.id,
        )(
          _.updateChapter(chapter.id, who),
        )
      }
    }

  // rewrites the whole chapter because of `forceVariation`. Very inefficient.
  def promote(studyId: Study.Id, position: Position.Ref, toMainline: Boolean)(who: Who): Funit =
    sequenceStudyWithChapter(studyId, position.chapterId) {
      case Study.WithChapter(study, chapter) =>
        Contribute(who.u, study) {
          chapter.updateRoot { root =>
            root.withChildren { children =>
              if (toMainline) children.promoteToMainlineAt(position.path)
              else children.promoteUpAt(position.path).map(_._1)
            }
          } match {
            case Some(newChapter)
                if (chapter.root.gameMainlinePath
                  .fold(true)(gmp => gmp.isOnPathOf(newChapter.root.mainlinePath))) =>
              chapterRepo.update(newChapter) >>-
                sendTo(study.id)(_.promote(position, toMainline, who)) >>
                newChapter.root.children
                  .nodesOn {
                    newChapter.root.mainlinePath.intersect(position.path)
                  }
                  .collect {
                    case (node, path) if node.forceVariation =>
                      doForceVariation(
                        Study.WithChapter(study, newChapter),
                        path,
                        force = false,
                        who,
                      )
                  }
                  .sequenceFu
                  .void
            case _ =>
              fufail(s"Invalid promoteToMainline $studyId $position") >>-
                reloadSriBecauseOf(study, who.sri, chapter.id)
          }
        }
    }

  def forceVariation(studyId: Study.Id, position: Position.Ref, force: Boolean)(who: Who): Funit =
    sequenceStudyWithChapter(studyId, position.chapterId) { sc =>
      Contribute(who.u, sc.study) {
        doForceVariation(sc, position.path, force, who)
      }
    }

  private def doForceVariation(sc: Study.WithChapter, path: Path, force: Boolean, who: Who): Funit =
    sc.chapter.forceVariation(force, path) match {
      case Some(newChapter)
          if (sc.chapter.root.gameMainlinePath
            .fold(true)(gmp => !path.isOnPathOf(gmp))) =>
        chapterRepo.forceVariation(force)(newChapter, path) >>-
          sendTo(sc.study.id)(_.forceVariation(Position(newChapter, path).ref, force, who))
      case _ =>
        fufail(s"Invalid forceVariation ${Position(sc.chapter, path)} $force") >>-
          reloadSriBecauseOf(sc.study, who.sri, sc.chapter.id)
    }

  def setRole(studyId: Study.Id, userId: User.ID, roleStr: String)(who: Who) =
    sequenceStudy(studyId) { study =>
      (canActAsOwner(study, who.u) >>| fuccess(
        study.isPostGameStudyWithOpponentPlayer(who.u) && !study.isPostGameStudyWithOpponentPlayer(
          userId,
        ),
      )) flatMap { allowed =>
        (allowed && study.isMember(userId)) ?? {
          val role    = StudyMember.Role.byId.getOrElse(roleStr, StudyMember.Role.Read)
          val members = study.members.update(userId, _.copy(role = role))
          studyRepo.setRole(study, userId, role) >>- onMembersChange(study, members, members.ids)
        }
      }
    }

  def invite(
      byUserId: User.ID,
      studyId: Study.Id,
      username: String,
      isPresent: User.ID => Fu[Boolean],
      onError: String => Unit,
  ) =
    sequenceStudy(studyId) { study =>
      inviter(byUserId, study, username, isPresent)
        .addEffects(
          err => onError(err.getMessage),
          user => {
            val members = study.members + StudyMember.make(user)
            onMembersChange(study, members, members.ids)
          },
        )
        .void
    }

  def kick(studyId: Study.Id, userId: User.ID)(who: Who) =
    sequenceStudy(studyId) { study =>
      studyRepo.isAdminMember(study, who.u) flatMap { isAdmin =>
        val allowed = study.isMember(userId) && {
          (isAdmin && !study.isOwner(userId)) ||
          (study.isOwner(who.u) ^ (who.u == userId)) ||
          (study.isPostGameStudyWithOpponentPlayer(who.u) && !study
            .isPostGameStudyWithOpponentPlayer(userId))
        }
        allowed ?? {
          studyRepo.removeMember(study, userId) >>- {
            onMembersChange(study, (study.members - userId), study.members.ids)
            if (study.isPrivate) sendTo(study.id)(_.kick(userId))
          }
        }
      }
    }

  def isContributor = studyRepo.isContributor _
  def isMember      = studyRepo.isMember _
  def isAdminMember = studyRepo.isAdminMember _

  private def onMembersChange(
      study: Study,
      members: StudyMembers,
      sendToUserIds: Iterable[User.ID],
  ): Unit = {
    sendTo(study.id)(_.reloadMembers(members, sendToUserIds))
    indexStudy(study)
  }

  def setShapes(studyId: Study.Id, position: Position.Ref, shapes: Shapes)(who: Who) =
    sequenceStudy(studyId) { study =>
      Contribute(who.u, study) {
        chapterRepo.byIdAndStudy(position.chapterId, study.id) flatMap {
          _ ?? { chapter =>
            chapter.setShapes(shapes, position.path) match {
              case Some(newChapter) =>
                studyRepo.updateNow(study)
                chapterRepo.setShapes(shapes)(newChapter, position.path) >>-
                  sendTo(study.id)(_.setShapes(position, shapes, who))
              case None =>
                fufail(s"Invalid setShapes $position $shapes") >>-
                  reloadSriBecauseOf(study, who.sri, chapter.id)
            }
          }
        }
      }
    }

  def setClock(studyId: Study.Id, position: Position.Ref, clock: Option[Centis])(who: Who): Funit =
    sequenceStudyWithChapter(studyId, position.chapterId) {
      doSetClock(_, position, clock)(who)
    }

  private def doSetClock(sc: Study.WithChapter, position: Position.Ref, clock: Option[Centis])(
      who: Who,
  ): Funit =
    sc.chapter.setClock(clock, position.path) match {
      case Some(newChapter) =>
        studyRepo.updateNow(sc.study)
        chapterRepo.setClock(clock)(newChapter, position.path) >>-
          sendTo(sc.study.id)(_.setClock(position, clock, who))
      case None =>
        fufail(s"Invalid setClock $position $clock") >>-
          reloadSriBecauseOf(sc.study, who.sri, position.chapterId)
    }

  def setTag(studyId: Study.Id, setTag: actorApi.SetTag)(who: Who) =
    sequenceStudyWithChapter(studyId, setTag.chapterId) { case Study.WithChapter(study, chapter) =>
      Contribute(who.u, study) {
        doSetTags(study, chapter, StudyTags(chapter.tags + setTag.tag), who)
      }
    }

  def setTags(studyId: Study.Id, chapterId: Chapter.Id, tags: Tags)(who: Who) =
    sequenceStudyWithChapter(studyId, chapterId) { case Study.WithChapter(study, chapter) =>
      Contribute(who.u, study) {
        doSetTags(study, chapter, tags, who)
      }
    }

  private def doSetTags(study: Study, oldChapter: Chapter, tags: Tags, who: Who): Funit = {
    val chapter = oldChapter.copy(tags = tags)
    (chapter.tags != oldChapter.tags) ?? {
      chapterRepo.setTagsFor(chapter) >> {
        StudyTags.setRootClockFromTags(chapter) ?? { c =>
          doSetClock(Study.WithChapter(study, c), Position(c, Path.root).ref, c.root.clock)(who)
        }
      } >>-
        sendTo(study.id)(_.setTags(chapter.id, chapter.tags, who))
    } >>- indexStudy(study)
  }

  def setComment(studyId: Study.Id, position: Position.Ref, text: Comment.Text)(who: Who) =
    sequenceStudyWithChapter(studyId, position.chapterId) {
      case Study.WithChapter(study, chapter) =>
        Contribute(who.u, study) {
          lightUserApi.async(who.u) flatMap {
            _ ?? { author =>
              val comment = Comment(
                id = Comment.Id.make,
                text = text,
                by = Comment.Author.User(author.id, author.name),
              )
              doSetComment(study, Position(chapter, position.path), comment, who)
            }
          }
        }
    }

  private def doSetComment(study: Study, position: Position, comment: Comment, who: Who): Funit =
    position.chapter.setComment(comment, position.path) match {
      case Some(newChapter) =>
        studyRepo.updateNow(study)
        newChapter.root.nodeAt(position.path) ?? { node =>
          node.comments.findBy(comment.by) ?? { c =>
            chapterRepo.setComments(node.comments.filterEmpty)(newChapter, position.path) >>- {
              sendTo(study.id)(_.setComment(position.ref, c, who))
              indexStudy(study)
            }
          }
        }
      case None =>
        fufail(s"Invalid setComment ${study.id} $position") >>-
          reloadSriBecauseOf(study, who.sri, position.chapter.id)
    }

  def deleteComment(studyId: Study.Id, position: Position.Ref, id: Comment.Id)(who: Who) =
    sequenceStudyWithChapter(studyId, position.chapterId) {
      case Study.WithChapter(study, chapter) =>
        Contribute(who.u, study) {
          chapter.deleteComment(id, position.path) match {
            case Some(newChapter) =>
              chapterRepo.update(newChapter) >>-
                sendTo(study.id)(_.deleteComment(position, id, who)) >>-
                indexStudy(study)
            case None =>
              fufail(s"Invalid deleteComment $studyId $position $id") >>-
                reloadSriBecauseOf(study, who.sri, chapter.id)
          }
        }
    }

  def toggleGlyph(studyId: Study.Id, position: Position.Ref, glyph: Glyph)(who: Who) =
    sequenceStudyWithChapter(studyId, position.chapterId) {
      case Study.WithChapter(study, chapter) =>
        Contribute(who.u, study) {
          chapter.toggleGlyph(glyph, position.path) match {
            case Some(newChapter) =>
              studyRepo.updateNow(study)
              newChapter.root.nodeAt(position.path) ?? { node =>
                chapterRepo.setGlyphs(node.glyphs)(newChapter, position.path) >>-
                  newChapter.root.nodeAt(position.path).foreach { node =>
                    sendTo(study.id)(_.setGlyphs(position, node.glyphs, who))
                  }
              }
            case None =>
              fufail(s"Invalid toggleGlyph $studyId $position $glyph") >>-
                reloadSriBecauseOf(study, who.sri, chapter.id)
          }
        }
    }

  def setGamebook(studyId: Study.Id, position: Position.Ref, gamebook: Gamebook)(who: Who) =
    sequenceStudyWithChapter(studyId, position.chapterId) {
      case Study.WithChapter(study, chapter) =>
        Contribute(who.u, study) {
          chapter.setGamebook(gamebook, position.path) match {
            case Some(newChapter) =>
              studyRepo.updateNow(study)
              chapterRepo.setGamebook(gamebook)(newChapter, position.path) >>- {
                sendTo(study.id)(_.setGamebook(position, gamebook, who))
                indexStudy(study)
              }
            case None =>
              fufail(s"Invalid setGamebook $studyId $position") >>-
                reloadSriBecauseOf(study, who.sri, chapter.id)
          }
        }
    }

  def addChapter(studyId: Study.Id, data: ChapterMaker.Data, sticky: Boolean)(who: Who): Funit =
    data.manyGames match {
      case Some(datas) =>
        lila.common.Future.applySequentially(datas) { data =>
          addChapter(studyId, data, sticky)(who)
        }
      case _ =>
        sequenceStudy(studyId) { study =>
          Contribute(who.u, study) {
            makeAndAddChapter(study, _ => sticky, who, data.initial option (_.isEmptyInitial)) {
              chapterMaker(study, data, _, who.u)
            }.void
          }
        }
    }

  // none if the user can't contribute, or if there are too many chapters
  def importUsi(studyId: Study.Id, line: UsiImport, data: ChapterMaker.Data)(
      who: Who,
  ): Fu[Option[Chapter]] =
    sequenceStudyOption(studyId) { study =>
      study.canContribute(who.u) ?? makeAndAddChapter(
        study,
        // the position can't stay on the replaced chapter
        sticky = replaced => study.settings.sticky || replaced,
        who,
        data.initial option (_.isPristine),
      ) { order =>
        fuccess(chapterMaker.fromUsi(study, line, data, order, who.u))
      }
    }

  // replaces: whether the new chapter takes the place of the first one
  private def makeAndAddChapter(
      study: Study,
      sticky: Boolean => Boolean,
      who: Who,
      replaces: Option[Chapter => Boolean],
  )(make: Int => Fu[Chapter]): Fu[Option[Chapter]] =
    chapterRepo.countByStudyId(study.id) flatMap { count =>
      if (count >= Study.maxChapters) fuccess(none)
      else
        chapterRepo.nextOrderByStudy(study.id) flatMap { order =>
          make(order) flatMap { chapter =>
            replaces.?? { isReplaced =>
              chapterRepo.firstByStudy(study.id) flatMap {
                _.filter(isReplaced) ?? { chapterRepo.delete(_) inject true }
              }
            } flatMap { replaced =>
              doAddChapter(study, chapter, sticky(replaced), who) inject chapter.some
            }
          } addFailureEffect { case u =>
            logger.error(s"StudyApi.addChapter to ${study.id}", u)
          }
        }
    }

  def rename(studyId: Study.Id, name: Study.Name): Funit =
    sequenceStudy(studyId) { old =>
      val study = old.copy(name = name)
      studyRepo.updateSomeFields(study) >>- indexStudy(study)
    }

  def importNotations(studyId: Study.Id, datas: List[ChapterMaker.Data], sticky: Boolean)(
      who: Who,
  ) =
    lila.common.Future.applySequentially(datas) { data =>
      addChapter(studyId, data, sticky)(who)
    }

  /** API import: unlike the web import, reject (without creating any chapter) non-contributors,
    * invalid notation, and imports exceeding the chapter limit.
    */
  def importNotationsApi(
      studyId: Study.Id,
      notations: List[String],
  )(who: Who): Fu[Either[ImportNotationsError, List[Chapter.IdName]]] =
    if (notations.isEmpty) fuccess(Left(ImportNotationsError.Invalid("No notation provided")))
    else
      // Pre-check capacity before parsing, so imports to a full study cost no CPU.
      // The authoritative permission/capacity checks and the whole write loop run
      // inside one sequencer task, so concurrent imports cannot interleave and
      // produce partial imports or report another request's chapter IDs.
      byId(studyId).flatMap {
        case None => fuccess(Left(ImportNotationsError.NotFound))
        case Some(_) =>
          chapterRepo.countByStudyId(studyId).flatMap { count =>
            if (count + notations.size > Study.maxChapters)
              fuccess(Left(ImportNotationsError.StudyFull))
            else
              // isValid alone accepts comment-only text; require at least one move
              notations.find(notation =>
                !NotationImport(notation, Nil).toOption.exists(_.root.children.nodes.nonEmpty),
              ) match {
                case Some(notation) =>
                  fuccess(
                    Left(
                      ImportNotationsError.Invalid(
                        s"Invalid notation: ${notation.take(64)}",
                      ),
                    ),
                  )
                case None =>
                  val datas = notations.map { notation =>
                    ChapterMaker.Data(
                      name = Chapter.Name(""),
                      notation = notation.some,
                      mode = ChapterMaker.Mode.Normal.key,
                    )
                  }
                  sequenceStudyOption(studyId) { study =>
                    if (!study.canContribute(who.u))
                      fuccess[Option[Either[ImportNotationsError, List[Chapter.IdName]]]](
                        Some(Left(ImportNotationsError.Forbidden)),
                      )
                    else
                      chapterRepo.countByStudyId(study.id).flatMap { count =>
                        if (count + datas.size > Study.maxChapters)
                          fuccess[Option[Either[ImportNotationsError, List[Chapter.IdName]]]](
                            Some(Left(ImportNotationsError.StudyFull)),
                          )
                        else addAll(study, datas, who, Nil).map(_.some)
                      }
                  } map { _.getOrElse(Left(ImportNotationsError.NotFound)) }
              }
          }
      }

  // Adds chapters one by one inside the current sequencer task, collecting the
  // IDs as they are created. A None from makeAndAddChapter means the study
  // filled up despite the pre-checks; stop instead of reporting a partial batch
  // as a success.
  private def addAll(
      study: Study,
      datas: List[ChapterMaker.Data],
      who: Who,
      acc: List[Chapter.IdName],
  ): Fu[Either[ImportNotationsError, List[Chapter.IdName]]] =
    datas match {
      case Nil => fuccess(Right(acc.reverse))
      case data :: rest =>
        makeAndAddChapter(
          study,
          _ => false,
          who,
          data.initial option (_.isEmptyInitial),
        ) { order =>
          chapterMaker(study, data, order, who.u)
        } flatMap {
          case Some(chapter) =>
            addAll(study, rest, who, Chapter.IdName(chapter.id, chapter.name) :: acc)
          case None => fuccess(Left(ImportNotationsError.StudyFull))
        }
    }

  def doAddChapter(study: Study, chapter: Chapter, sticky: Boolean, who: Who) =
    chapterRepo.insert(chapter) >> {
      val newStudy = study withChapter chapter
      (sticky ?? studyRepo.updateSomeFields(newStudy)) >>-
        sendTo(study.id)(_.addChapter(newStudy.position, sticky, who))
    } >>
      studyRepo.updateNow(study) >>-
      indexStudy(study)

  def setChapter(studyId: Study.Id, chapterId: Chapter.Id)(who: Who) =
    sequenceStudy(studyId) { study =>
      study.canContribute(who.u) ?? doSetChapter(study, chapterId, who)
    }

  private def doSetChapter(study: Study, chapterId: Chapter.Id, who: Who) =
    (study.position.chapterId != chapterId) ?? {
      chapterRepo.byIdAndStudy(chapterId, study.id) flatMap {
        _ ?? { chapter =>
          val newStudy = study withChapter chapter
          studyRepo.updateSomeFields(newStudy) >>-
            sendTo(study.id)(_.changeChapter(newStudy.position, who))
        }
      }
    }

  def editChapter(studyId: Study.Id, data: ChapterMaker.EditData)(who: Who) =
    sequenceStudy(studyId) { study =>
      Contribute(who.u, study) {
        chapterRepo.byIdAndStudy(data.id, studyId) flatMap {
          _ ?? { chapter =>
            val name = Chapter fixName data.name
            val newChapter = chapter.copy(
              name = name,
              practice = data.isPractice option true,
              gamebook = data.isGamebook option true,
              conceal = (chapter.conceal, data.isConceal) match {
                case (None, true)     => Chapter.Ply(chapter.root.ply).some
                case (Some(_), false) => None
                case _                => chapter.conceal
              },
              setup = chapter.setup.copy(orientation = data.realOrientation),
              description = data.hasDescription option {
                chapter.description | "-"
              },
            )
            if (chapter == newChapter) funit
            else
              chapterRepo.update(newChapter) >> {
                if (chapter.conceal != newChapter.conceal) {
                  (newChapter.conceal.isDefined && study.position.chapterId == chapter.id).?? {
                    val newPosition = study.position.withPath(Path.root)
                    studyRepo.setPosition(study.id, newPosition)
                  } >>-
                    sendTo(study.id)(_.reloadAll)
                } else
                  fuccess {
                    val shouldReload =
                      (newChapter.setup.orientation != chapter.setup.orientation) ||
                        (newChapter.practice != chapter.practice) ||
                        (newChapter.gamebook != chapter.gamebook) ||
                        (newChapter.description != chapter.description)
                    if (shouldReload) sendTo(study.id)(_.updateChapter(chapter.id, who))
                    else reloadChapters(study)
                  }
              }
          } >>- indexStudy(study)
        }
      }
    }

  def descChapter(studyId: Study.Id, data: ChapterMaker.DescData)(who: Who) =
    sequenceStudy(studyId) { study =>
      Contribute(who.u, study) {
        chapterRepo.byIdAndStudy(data.id, studyId) flatMap {
          _ ?? { chapter =>
            val newChapter = chapter.copy(
              description = data.desc.take(2500).some.filter(_.nonEmpty),
            )
            (chapter != newChapter) ?? {
              chapterRepo.update(newChapter) >>- {
                sendTo(study.id)(_.descChapter(newChapter.id, newChapter.description, who))
                indexStudy(study)
              }
            }
          }
        }
      }
    }

  def deleteChapter(studyId: Study.Id, chapterId: Chapter.Id)(who: Who) =
    sequenceStudy(studyId) { study =>
      Contribute(who.u, study) {
        chapterRepo.byIdAndStudy(chapterId, studyId) flatMap {
          _ ?? { chapter =>
            chapterRepo.orderedMetadataByStudy(studyId).flatMap { chaps =>
              // deleting the only chapter? Automatically create an empty one
              if (chaps.sizeIs < 2) {
                chapterMaker(
                  study,
                  ChapterMaker.Data(Chapter.Name("Chapter 1")),
                  1,
                  who.u,
                ) flatMap { c =>
                  doAddChapter(study, c, sticky = true, who) >> doSetChapter(study, c.id, who)
                }
              } // deleting the current chapter? Automatically move to another one
              else
                (study.position.chapterId == chapterId).?? {
                  chaps.find(_.id != chapterId) ?? { newChap =>
                    doSetChapter(study, newChap.id, who)
                  }
                }
            } >> chapterRepo.delete(chapter.id) >>- reloadChapters(study)
          } >>- indexStudy(study)
        }
      }
    }

  def sortChapters(studyId: Study.Id, chapterIds: List[Chapter.Id])(who: Who) =
    sequenceStudy(studyId) { study =>
      Contribute(who.u, study) {
        chapterRepo.sort(study, chapterIds) >>- reloadChapters(study)
      }
    }

  def setTopics(studyId: Study.Id, topicStrs: List[String])(who: Who) =
    sequenceStudy(studyId) { study =>
      Contribute(who.u, study) {
        val topics    = StudyTopics.fromStrs(topicStrs)
        val newStudy  = study.copy(topics = topics.some)
        val newTopics = study.topics.fold(topics)(topics.diff)
        (study != newStudy) ?? {
          studyRepo.updateTopics(newStudy) >>
            topicApi.userTopicsAdd(who.u, newTopics) >>- {
              sendTo(study.id)(_.setTopics(topics, who))
              indexStudy(study)
              topicApi.recompute()
            }
        }
      }
    }

  def addTopics(studyId: Study.Id, topics: List[String]) =
    sequenceStudy(studyId) { study =>
      studyRepo.updateTopics(study addTopics StudyTopics.fromStrs(topics))
    }

  def editStudy(studyId: Study.Id, data: Study.Data)(who: Who) =
    sequenceStudy(studyId) { study =>
      canActAsOwner(study, who.u) flatMap { asOwner =>
        data.settings.ifTrue(asOwner) ?? { settings =>
          val newStudy = study.copy(
            name = Study toName data.name,
            settings = settings,
            visibility = data.vis,
            description = data.description.map(_.take(2500)),
            icon = data.icon.flatMap(lila.common.String.iconSanityCheck),
            lang =
              data.lang.filter(dl => lila.i18n.LangList.allByLangCodesSorted.exists(_._1 == dl)),
          )
          (newStudy != study) ?? {
            studyRepo.updateSomeFields(newStudy) >>-
              sendTo(study.id)(_.reloadAll) >>-
              indexStudy(study)
          }
        }
      }
    }

  def delete(study: Study) =
    sequenceStudy(study.id) { study =>
      chatApi.deleteChat(Chat.Id(study.id.value))
      studyRepo.delete(study) >>
        chapterRepo.deleteByStudy(study) >>-
        Bus.publish(RemoveStudy(study.id.value), "study")
    }

  def like(studyId: Study.Id, v: Boolean)(who: Who): Funit =
    studyRepo.like(studyId, who.u, v) map { likes =>
      sendTo(studyId)(_.setLiking(Study.Liking(likes, v), who))
      Bus.publish(actorApi.StudyLikes(studyId, likes), "studyLikes")
      if (v) studyRepo byId studyId foreach {
        _ foreach { study =>
          if (who.u != study.ownerId && study.isPublic)
            timeline ! (Propagate(
              StudyLike(who.u, study.id.value, study.name.value),
            ) toFollowersOf who.u)
        }
      }
    }

  def resetAllRanks = studyRepo.resetAllRanks

  def analysisRequest(studyId: Study.Id, chapterId: Chapter.Id, who: Who): Funit =
    sequenceStudyWithChapter(studyId, chapterId) { case Study.WithChapter(study, chapter) =>
      Contribute(who.u, study) {
        serverEvalRequester(study, chapter, who.u) {
          sendTo(study.id)(_.serverEvalDeclined(chapter.id, who.sri))
        }
      }
    }

  def adminInvite(studyId: Study.Id, me: User): Funit =
    sequenceStudy(studyId) { inviter.admin(_, me) }

  def erase(user: User) =
    studyRepo.allIdsByOwner(user.id) flatMap { ids =>
      chatApi.deleteChats(ids.map(id => Chat.Id(id.value)))
      studyRepo.deleteByIds(ids) >>
        chapterRepo.deleteByStudyIds(ids) >>- {
          if (ids.nonEmpty) Bus.publish(RemoveStudies(ids.map(_.value)), "study")
        }
    } flatMap { _ =>
      // other users' studies
      for {
        joined <- studyRepo.allByMember(user.id)
        _      <- studyRepo.removeMemberFromAll(user.id)
      } yield joined foreach indexStudy
    }

  private def indexStudy(study: Study) =
    Bus.publish(actorApi.SaveStudy(study), "study")

  private def reloadSriBecauseOf(study: Study, sri: Sri, chapterId: Chapter.Id) =
    sendTo(study.id)(_.reloadSriBecauseOf(sri, chapterId))

  private def reloadChapters(study: Study) =
    chapterRepo.orderedMetadataByStudy(study.id).foreach { chapters =>
      sendTo(study.id)(_ reloadChapters chapters)
    }

  private def canActAsOwner(study: Study, userId: User.ID): Fu[Boolean] =
    fuccess(study isOwner userId) >>| studyRepo.isAdminMember(study, userId)

  import alleycats.Zero
  private def Contribute[A](userId: User.ID, study: Study)(f: => A)(implicit default: Zero[A]): A =
    if (study canContribute userId) f else default.zero

  // work around circular dependency
  private var socket: Option[StudySocket]           = None
  private[study] def registerSocket(s: StudySocket) = { socket = s.some }
  private def sendTo(studyId: Study.Id)(f: StudySocket => Study.Id => Unit): Unit =
    socket foreach { s =>
      f(s)(studyId)
    }
}

sealed trait ImportNotationsError
object ImportNotationsError {
  case object NotFound                extends ImportNotationsError
  case object Forbidden               extends ImportNotationsError
  case object StudyFull               extends ImportNotationsError
  case class Invalid(message: String) extends ImportNotationsError
}
