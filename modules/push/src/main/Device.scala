package lila.push

import org.joda.time.DateTime

final private case class Device(
    _id: String,      // Firebase token
    platform: String, // always "firebase" (DeviceApi.register)
    userId: String,
    seenAt: DateTime,
)
