package lila.push

import java.time.Instant

final private case class Device(
    _id: String,      // Firebase token
    platform: String, // always "firebase" (DeviceApi.register)
    userId: String,
    seenAt: Instant,
)
