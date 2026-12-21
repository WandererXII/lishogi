package lila.user

import org.joda.time.DateTime

import lila.db.dsl._

case class Note(
    _id: String,
    from: User.ID,
    to: User.ID,
    text: String,
    mod: Boolean,
    dox: Boolean,
    date: DateTime,
) {
  def userIds            = List(from, to)
  def isFrom(user: User) = user.id == from
}

final class NoteApi(
    userRepo: UserRepo,
    coll: Coll,
)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  import reactivemongo.api.bson._
  implicit private val noteBSONHandler: BSONDocumentHandler[Note] = Macros.handler[Note]

  // Restricted notes are left out in the query, so that they don't use up the limit
  private def modNotes(withDox: Boolean) =
    $doc("mod" -> true) ++ (!withDox ?? $doc("dox" -> false))

  def get(user: User, me: User, isMod: Boolean, withDox: Boolean): Fu[List[Note]] =
    coll
      .find(
        $doc("to" -> user.id) ++ {
          if (isMod)
            $or(
              $doc("from" -> me.id),
              modNotes(withDox),
            )
          else $doc("from" -> me.id)
        },
      )
      .sort($sort desc "date")
      .cursor[Note]()
      .list(20)

  def forMod(id: User.ID, withDox: Boolean): Fu[List[Note]] =
    coll
      .find($doc("to" -> id) ++ modNotes(withDox))
      .sort($sort desc "date")
      .cursor[Note]()
      .list(20)

  def forMod(ids: List[User.ID]): Fu[List[Note]] =
    coll
      .find($doc("to" $in ids, "mod" -> true))
      .sort($sort desc "date")
      .cursor[Note]()
      .list(50)

  def write(to: User, text: String, from: User, modOnly: Boolean, dox: Boolean): Funit = {

    val note = Note(
      _id = lila.common.ThreadLocalRandom nextString 8,
      from = from.id,
      to = to.id,
      text = text,
      mod = modOnly,
      dox = modOnly && (dox || Title.containsShogiOrJpId(text)),
      date = DateTime.now,
    )

    coll.insert.one(note).void

  }

  def lishogiWrite(to: User, text: String) =
    userRepo.lishogi flatMap {
      _ ?? {
        write(to, text, _, modOnly = true, dox = false)
      }
    }

  def byId(id: String): Fu[Option[Note]] = coll.byId[Note](id)

  def delete(id: String) = coll.delete.one($id(id))

  def erase(user: User) = coll.delete.one($doc("from" -> user.id))
}
