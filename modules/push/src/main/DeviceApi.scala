package lila.push

import org.joda.time.DateTime
import reactivemongo.api.bson._

import lila.db.dsl._
import lila.user.User

final private class DeviceApi(coll: Coll)(implicit ec: scala.concurrent.ExecutionContext) {

  implicit private val DeviceBSONHandler: BSONDocumentHandler[Device] = Macros.handler[Device]

  private[push] def findLastManyByUserId(platform: String, max: Int)(
      userId: String,
  ): Fu[List[Device]] =
    coll
      .find(
        $doc(
          "platform" -> platform,
          "userId"   -> userId,
        ),
      )
      .sort($doc("seenAt" -> -1))
      .cursor[Device]()
      .list(max)

  // only firebase devices are ever read (FirebasePush)
  def register(user: User, platform: String, deviceId: String): Funit =
    (platform == "firebase") ?? {
      lila.mon.push.register.in(platform).increment()
      coll.update
        .one(
          $id(deviceId),
          Device(
            _id = deviceId,
            platform = platform,
            userId = user.id,
            seenAt = DateTime.now,
          ),
          upsert = true,
        )
        .void
    }

  def unregister(user: User): Funit = unregisterByUserId(user.id)

  def unregisterByUserId(userId: User.ID): Funit = {
    lila.mon.push.register.out.increment()
    coll.delete.one($doc("userId" -> userId)).void
  }

  def delete(device: Device) =
    coll.delete.one($id(device._id)).void
}
