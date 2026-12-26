package lila.push

import scala.concurrent.duration._

import play.api.i18n.Lang
import play.api.libs.json._

import akka.actor._

import lila.challenge.Challenge
import lila.common.Future
import lila.common.LightUser
import lila.common.String.shorten
import lila.game.Game
import lila.game.Namer
import lila.game.Pov
import lila.hub.actorApi.map.Tell
import lila.hub.actorApi.round.IsOnGame
import lila.hub.actorApi.round.MoveEvent
import lila.i18n.{ I18nKeys => trans }
import lila.push.FirebasePush.Extra
import lila.user.User

final private class PushApi(
    firebasePush: FirebasePush,
    webPush: WebPush,
    userRepo: lila.user.UserRepo,
    implicit val lightUser: LightUser.Getter,
    proxyRepo: lila.round.GameProxyRepo,
    roundJson: RoundJson,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: ActorSystem,
) {

  def finish(game: Game): Funit =
    if (!game.isCorrespondence || game.hasAi || game.aborted) funit
    else
      game.userIds
        .map { userId =>
          Pov.ofUserId(game, userId) ?? { pov =>
            IfAway(pov) {
              withOpponentName(userId, pov) { (opponent, lang) =>
                pushToAll(
                  userId,
                  _.finish,
                  PushApi.Data(
                    title = pov.win match {
                      case Some(true)  => trans.youWon.txt()(lang)
                      case Some(false) => trans.youLost.txt()(lang)
                      case _           => trans.gameWasDraw.txt()(lang)
                    },
                    body = trans.gameWithXIsOver.txt(opponent)(lang),
                    stacking = Stacking.GameFinish,
                    payload = Json.obj(
                      "userId" -> userId,
                      "userData" -> Json.obj(
                        "type"   -> "gameFinish",
                        "gameId" -> game.id,
                        "fullId" -> pov.fullId,
                      ),
                    ),
                  ),
                  roundExtra(pov),
                )
              }
            }
          }
        }
        .sequenceFu
        .void

  def move(move: MoveEvent): Funit =
    Future.delay(2 seconds) {
      proxyRepo.game(move.gameId) flatMap {
        _.filter(_.playable) ?? { game =>
          val pov = Pov(game, game.player.color)
          game.player.userId ?? { userId =>
            IfAway(pov) {
              withOpponentName(userId, pov) { (opponent, lang) =>
                game.usis.lastOption ?? { _ =>
                  pushToAll(
                    userId,
                    _.move,
                    PushApi.Data(
                      title = trans.itsYourTurn.txt()(lang),
                      body = trans.xPlayedAMove.txt(opponent)(lang),
                      stacking = Stacking.GameMove,
                      payload = Json.obj(
                        "userId"   -> userId,
                        "userData" -> corresGameJson(pov, "gameMove"),
                      ),
                    ),
                    roundExtra(pov),
                  )
                }
              }
            }
          }
        }
      }
    }

  def takebackOffer(gameId: Game.ID): Funit =
    Future.delay(1 seconds) {
      proxyRepo.game(gameId) flatMap {
        _.filter(_.playable).?? { game =>
          game.players.collectFirst {
            case p if p.isProposingTakeback => Pov(game, game opponent p)
          } ?? { pov => // the pov of the receiver
            pov.player.userId ?? { userId =>
              IfAway(pov) {
                withOpponentName(userId, pov) { (opponent, lang) =>
                  pushToAll(
                    userId,
                    _.takeback,
                    PushApi.Data(
                      title = trans.takebackOffer.txt()(lang),
                      body = trans.xProposesTakeback.txt(opponent)(lang),
                      stacking = Stacking.GameTakebackOffer,
                      payload = Json.obj(
                        "userId"   -> userId,
                        "userData" -> corresGameJson(pov, "gameTakebackOffer"),
                      ),
                    ),
                    roundExtra(pov),
                  )
                }
              }
            }
          }
        }
      }
    }

  def drawOffer(gameId: Game.ID): Funit =
    Future.delay(1 seconds) {
      proxyRepo.game(gameId) flatMap {
        _.filter(_.playable).?? { game =>
          game.players.collectFirst {
            case p if p.isOfferingDraw => Pov(game, game opponent p)
          } ?? { pov => // the pov of the receiver
            pov.player.userId ?? { userId =>
              IfAway(pov) {
                withOpponentName(userId, pov) { (opponent, lang) =>
                  pushToAll(
                    userId,
                    _.drawOffer,
                    PushApi.Data(
                      title = trans.drawOffer.txt()(lang),
                      body = trans.xOffersDraw.txt(opponent)(lang),
                      stacking = Stacking.GameDrawOffer,
                      payload = Json.obj(
                        "userId"   -> userId,
                        "userData" -> corresGameJson(pov, "gameDrawOffer"),
                      ),
                    ),
                    roundExtra(pov),
                  )
                }
              }
            }
          }
        }
      }
    }

  def corresAlarm(pov: Pov): Funit =
    pov.player.userId ?? { userId =>
      withOpponentName(userId, pov) { (opponent, lang) =>
        pushToAll(
          userId,
          _.corresAlarm,
          PushApi.Data(
            title = trans.timeAlmostUp.txt()(lang),
            body = trans.aboutToLoseOnTimeAgainstX.txt(opponent)(lang),
            stacking = Stacking.GameMove,
            payload = Json.obj(
              "userId"   -> userId,
              "userData" -> corresGameJson(pov, "corresAlarm"),
            ),
          ),
          roundExtra(pov),
        )
      }
    }

  private def corresGameJson(pov: Pov, typ: String) =
    Json.obj(
      "type"   -> typ,
      "gameId" -> pov.gameId,
      "fullId" -> pov.fullId,
    )

  def newMsg(t: lila.msg.MsgThread): Funit =
    lightUser(t.lastMsg.user) flatMap {
      _ ?? { sender =>
        userRepo.isKid(t other sender) flatMap {
          !_ ?? {
            pushToAll(
              t other sender,
              _.message,
              PushApi.Data(
                title = sender.name,
                body = shorten(t.lastMsg.text, 57 - 3, "..."),
                stacking = Stacking.NewMessage,
                payload = Json.obj(
                  "userId" -> t.other(sender),
                  "userData" -> Json.obj(
                    "type"     -> "newMessage",
                    "threadId" -> sender.id,
                  ),
                ),
              ),
            )
          }
        }
      }
    }

  def challengeCreate(c: Challenge): Funit =
    c.destUser ?? { dest =>
      c.challengerUser.ifFalse(c.hasClock) ?? { challenger =>
        lightUser(challenger.id) flatMap {
          _ ?? { lightChallenger =>
            langOf(dest.id) flatMap { implicit lang =>
              pushToAll(
                dest.id,
                _.challenge.create,
                PushApi.Data(
                  title = trans.xChallengesYou.txt(
                    s"${lightChallenger.name} (${challenger.rating.show})",
                  ),
                  body = describeChallenge(c),
                  stacking = Stacking.ChallengeCreate,
                  payload = Json.obj(
                    "userId" -> dest.id,
                    "userData" -> Json.obj(
                      "type"        -> "challengeCreate",
                      "challengeId" -> c.id,
                    ),
                  ),
                ),
              )
            }
          }
        }
      }
    }

  def challengeAccept(c: Challenge, joinerId: Option[String]): Funit =
    // notify the challenger only if they move first (gote in handicap or gote-to-move positions)
    c.challengerUser.ifTrue(
      !c.hasClock && c.finalColor == shogi.Position(c.initialSfen, c.variant).color,
    ) ?? { challenger =>
      joinerId ?? lightUser flatMap { lightJoiner =>
        langOf(challenger.id) flatMap { implicit lang =>
          pushToAll(
            challenger.id,
            _.challenge.accept,
            PushApi.Data(
              title = trans.xAcceptsYourChallenge.txt(
                lightJoiner.fold(trans.anonymousUser.txt())(_.name),
              ),
              body = describeChallenge(c),
              stacking = Stacking.ChallengeAccept,
              payload = Json.obj(
                "userId" -> challenger.id,
                "userData" -> Json.obj(
                  "type"        -> "challengeAccept",
                  "challengeId" -> c.id,
                ),
              ),
            ),
            proxyRepo.pov(c.id, c.finalColor) dmap { pov => Extra(fullId = pov.map(_.fullId)) },
          )
        }
      }
    }

  private type MonitorType = lila.mon.push.send.type => ((String, Boolean) => Unit)

  private def roundExtra(pov: Pov): Fu[Extra] =
    roundJson(pov) dmap { json => Extra(round = json.some) }

  // correspondence games waiting for the user
  private def badge(userId: User.ID): Fu[Int] =
    userRepo byId userId flatMap {
      _ ?? { user =>
        proxyRepo.urgentGamesMax(user, Game.maxPlaying) dmap {
          _.count(pov => pov.game.isCorrespondence && pov.isMyTurn)
        }
      }
    }

  // the notification is sent even without them
  private def withBadge(userId: User.ID, extra: => Fu[Extra]): Fu[Extra] =
    extra.logFailure(logger).nevermind(Extra()) zip
      badge(userId).dmap(_.some).logFailure(logger).nevermind(none) dmap { case (ext, nb) =>
        ext.copy(badge = nb)
      }

  private def pushToAll(
      userId: User.ID,
      monitor: MonitorType,
      data: PushApi.Data,
      extra: => Fu[Extra] = fuccess(Extra()),
  ): Funit =
    webPush(userId, data).addEffects { res =>
      monitor(lila.mon.push.send)("web", res.isSuccess)
    } zip
      firebasePush(userId, data, withBadge(userId, extra)).addEffects { res =>
        monitor(lila.mon.push.send)("firebase", res.isSuccess)
      } void

  private def describeChallenge(c: Challenge)(implicit lang: Lang) = {
    import lila.challenge.Challenge.TimeControl._
    List(
      c.mode.fold(trans.casual, trans.rated).txt(),
      c.timeControl match {
        case Unlimited         => trans.unlimited.txt()
        case Correspondence(d) => trans.nbDays.pluralSameTxt(d)
        case c: Clock          => c.show
      },
      lila.i18n.Translator.txt.literal(c.variant.key, Nil, lang),
    ) mkString " - "
  }

  private def IfAway(pov: Pov)(f: => Funit): Funit =
    lila.common.Bus.ask[Boolean]("roundSocket") { p =>
      Tell(pov.gameId, IsOnGame(pov.color, p))
    } flatMap {
      case true  => funit
      case false => f
    }

  private def langOf(userId: User.ID): Fu[Lang] =
    userRepo.langOf(userId).dmap(_ | lila.i18n.defaultLang)

  private def withOpponentName(userId: User.ID, pov: Pov)(f: (String, Lang) => Funit): Funit =
    langOf(userId) flatMap { lang =>
      Namer.playerText(pov.opponent)(lightUser, lang) flatMap { f(_, lang) }
    }
}

private object PushApi {

  case class Data(
      title: String,
      body: String,
      stacking: Stacking,
      payload: JsObject,
  )
}
