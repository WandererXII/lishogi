package lila.relation

import org.joda.time.DateTime
import reactivemongo.api.ReadPreference
import reactivemongo.api.bson._

import lila.db.dsl._
import lila.user.User

final private class RelationRepo(coll: Coll, userRepo: lila.user.UserRepo)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  import RelationRepo._

  def following(userId: ID) = relating(userId, Follow)

  def blocking(userId: ID) = relating(userId, Block)

  def freshFollowersFromSecondary(userId: ID): Fu[List[User.ID]] =
    coll
      .aggregateOne(readPreference = ReadPreference.secondaryPreferred) { implicit framework =>
        import framework._
        Match($doc("u2" -> userId, "r" -> Follow)) -> List(
          PipelineOperator(
            $doc(
              "$lookup" -> $doc(
                "from" -> userRepo.coll.name,
                "let"  -> $doc("uid" -> "$u1"),
                "pipeline" -> $arr(
                  $doc(
                    "$match" -> $doc(
                      "$expr" -> $doc(
                        "$and" -> $arr(
                          $doc("$eq" -> $arr("$_id", "$$uid")),
                          $doc(
                            "$gt" -> $arr(
                              s"$$${User.BSONFields.seenAt}",
                              DateTime.now.minusDays(10),
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                  $doc("$project" -> $id(true)),
                ),
                "as" -> "follower",
              ),
            ),
          ),
          Match("follower" $ne $arr()),
          Group(BSONNull)(
            "ids" -> PushField("u1"),
          ),
        )
      }
      .map(~_.flatMap(_.getAsOpt[List[User.ID]]("ids")))

  def followingLike(userId: ID, term: String): Fu[List[ID]] =
    User.startOfUsername(term) ?? { prefix =>
      coll.secondaryPreferred.distinctEasy[ID, List](
        "u2",
        $doc(
          "u1" -> userId,
          "u2" $startsWith prefix,
          "r" -> Follow,
        ),
      )
    }

  private def relating(userId: ID, relation: Relation): Fu[Set[ID]] =
    coll.distinctEasy[ID, Set](
      "u2",
      $doc(
        "u1" -> userId,
        "r"  -> relation,
      ),
    )

  def follow(u1: ID, u2: ID): Funit   = save(u1, u2, Follow)
  def unfollow(u1: ID, u2: ID): Funit = remove(u1, u2)
  def block(u1: ID, u2: ID): Funit    = save(u1, u2, Block)
  def unblock(u1: ID, u2: ID): Funit  = remove(u1, u2)

  def unfollowMany(u1: ID, u2s: Iterable[ID]): Funit =
    coll.delete.one($inIds(u2s map { makeId(u1, _) })).void

  def removeAllRelationsFrom(u1: ID): Funit = coll.delete.one($doc("u1" -> u1)).void

  def removeAllFollowers(u2: ID): Funit = coll.delete.one($doc("u2" -> u2, "r" -> Follow)).void

  private def save(u1: ID, u2: ID, relation: Relation): Funit =
    coll.update
      .one(
        $id(makeId(u1, u2)),
        $doc("u1" -> u1, "u2" -> u2, "r" -> relation),
        upsert = true,
      )
      .void
      .recover(lila.db.ignoreDuplicateKey)

  def remove(u1: ID, u2: ID): Funit = coll.delete.one($id(makeId(u1, u2))).void

  def drop(userId: ID, relation: Relation, nb: Int) =
    coll
      .find(
        $doc("u1" -> userId, "r" -> relation),
        $doc("_id" -> true).some,
      )
      .cursor[Bdoc]()
      .list(nb)
      .dmap {
        _.flatMap { _.string("_id") }
      } flatMap { ids =>
      coll.delete.one($inIds(ids)).void
    }
}

object RelationRepo {

  def makeId(u1: ID, u2: ID) = s"$u1/$u2"
}
