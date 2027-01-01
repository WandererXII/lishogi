package lila.streamer

import java.time.Instant
import scala.concurrent.ExecutionContextExecutor
import scala.concurrent.duration._
import scala.util.chaining._

import play.api.libs.json._
import play.api.libs.ws.WSClient

import akka.actor._
import akka.pattern.pipe

import lila.common.Bus
import lila.common.config.Secret
import lila.user.User

final private class Streaming(
    ws: WSClient,
    api: StreamerApi,
    isOnline: User.ID => Boolean,
    timeline: lila.hub.actors.Timeline,
    keyword: Stream.Keyword,
    alwaysFeatured: () => lila.common.Strings,
    googleApiKey: Secret,
    twitchApi: TwitchApi,
) extends Actor {

  import Stream._
  import YouTube.Reads._

  private case object Tick
  private case class Updated(
      streamers: List[Streamer],
      streams: LiveStreams,
      twitchOk: Boolean,
      youTube: YouTube.StreamsFetched,
  )

  // state is only read and written in `receive`
  private var liveStreams        = LiveStreams(Nil)
  private var twitchOk           = true
  private var prevYouTubeStreams = YouTube.StreamsFetched(Nil, Instant.ofEpochMilli(0))

  implicit def ec: ExecutionContextExecutor = context.dispatcher

  def receive = {

    case Streaming.Get => sender() ! liveStreams

    case Tick => updateStreams(liveStreams, twitchOk, prevYouTubeStreams).pipeTo(self).unit

    case Updated(streamers, streams, newTwitchOk, youTube) =>
      twitchOk = newTwitchOk
      prevYouTubeStreams = youTube
      publishStreams(streamers, streams)
      scheduleTick()

    case Status.Failure(e) =>
      logger.warn(s"streaming update: ${e.getMessage}")
      scheduleTick()
  }

  private def scheduleTick(): Unit =
    context.system.scheduler.scheduleOnce(62 seconds, self, Tick).unit

  self ! Tick

  private def updateStreams(
      prevStreams: LiveStreams,
      prevTwitchOk: Boolean,
      prevYouTube: YouTube.StreamsFetched,
  ): Fu[Updated] =
    for {
      streamerIds <- api.allListedIds
      activeIds = streamerIds.filter { id =>
        prevStreams.has(id) || isOnline(id.value)
      }
      streamers <- api.byIds(activeIds).dmap(_.filter(_.isListed))
      (twitchFetched, youTubeFetched) <-
        fetchTwitchStreams(streamers) zip fetchYouTubeStreams(streamers, prevYouTube)
      twitchStreams = twitchFetched getOrElse {
        if (prevTwitchOk) Streaming.keepTwitch(prevStreams, streamers) else Nil
      }
      youTubeStreams = Streaming.keepYouTube(youTubeFetched.list, streamers)
      streams = LiveStreams {
        lila.common.ThreadLocalRandom.shuffle {
          (twitchStreams ::: youTubeStreams) pipe dedupStreamers
        }
      }
      _ <- api.setLiveNow(streamers.filter(streams.has).map(_.id))
    } yield Updated(streamers, streams, twitchFetched.isDefined, youTubeFetched)

  private def publishStreams(streamers: List[Streamer], newStreams: LiveStreams) = {
    if (newStreams != liveStreams) {
      newStreams.streams filterNot { s =>
        liveStreams has s.streamer
      } foreach { s =>
        timeline ! {
          import lila.hub.actorApi.timeline.{ Propagate, StreamStart }
          Propagate(
            StreamStart(s.streamer.userId, s.streamer.name.value),
          ) toFollowersOf s.streamer.userId
        }
        Bus.publish(
          lila.hub.actorApi.streamer.StreamStart(s.streamer.userId),
          "streamStart",
        )
      }
    }
    liveStreams = newStreams
    streamers foreach { streamer =>
      streamer.twitch.foreach { t =>
        if (liveStreams.streams.exists(s => s.serviceName == "twitch" && s.is(streamer)))
          lila.mon.tv.streamer.present(s"${t.userId}@twitch").increment()
      }
      streamer.youTube.foreach { t =>
        if (liveStreams.streams.exists(s => s.serviceName == "youTube" && s.is(streamer)))
          lila.mon.tv.streamer.present(s"${t.channelId}@youtube").increment()
      }
    }
  }

  private def fetchTwitchStreams(streamers: List[Streamer]): Fu[Option[List[Twitch.Stream]]] =
    twitchApi
      .fetchStreams(streamers, 0, None)
      .map { twitchStreams =>
        twitchStreams
          .collect { case Twitch.TwitchStream(name, title, _) =>
            streamers.find { s =>
              s.twitch.exists(_.userId.toLowerCase == name.toLowerCase) && {
                title.toLowerCase.contains(keyword.toLowerCase) ||
                alwaysFeatured().value.exists(_.toLowerCase == s.userId)
              }
            } map { Twitch.Stream(name, title, _) }
          }
          .flatten
          .some
      }
      .recover { case e: Exception =>
        logger.warn(e.getMessage)
        none
      }

  private def fetchYouTubeStreams(
      streamers: List[Streamer],
      prev: YouTube.StreamsFetched,
  ): Fu[YouTube.StreamsFetched] = {
    val youtubeStreamers = streamers.filter(_.youTube.isDefined)
    val now              = nowInstant
    if (youtubeStreamers.isEmpty || googleApiKey.value.isEmpty) fuccess(prev)
    else
      ws.url("https://www.googleapis.com/youtube/v3/search")
        .withQueryStringParameters(
          "part"       -> "snippet",
          "type"       -> "video",
          "eventType"  -> "live",
          "q"          -> keyword.value,
          "maxResults" -> "50",
          "key"        -> googleApiKey.value,
        )
        .withRequestTimeout(10.seconds)
        .get()
        .flatMap { res =>
          res.json.validate[YouTube.Result](youtubeResultReads) match {
            case JsSuccess(data, _) =>
              fuccess(YouTube.StreamsFetched(data.streams(keyword, youtubeStreamers), now))
            case JsError(err) =>
              fufail(s"youtube ${res.status} $err ${res.body.take(500)}")
          }
        }
        .monSuccess(_.tv.streamer.youTube)
        .recover { case e: Exception =>
          logger.warn(e.getMessage)
          YouTube.StreamsFetched(if (prev.ok) prev.list else Nil, now, ok = false)
        }
  }

  def dedupStreamers(streams: List[Stream]): List[Stream] =
    streams
      .foldLeft((Set.empty[Streamer.Id], List.empty[Stream])) {
        case ((streamerIds, streams), stream) if streamerIds(stream.streamer.id) =>
          (streamerIds, streams)
        case ((streamerIds, streams), stream) =>
          (streamerIds + stream.streamer.id, stream :: streams)
      }
      ._2
}

object Streaming {

  case object Get

  def keepTwitch(prev: LiveStreams, streamers: List[Streamer]): List[Stream.Twitch.Stream] =
    prev.streams.collect { case s: Stream.Twitch.Stream => s } flatMap { s =>
      streamers.find { st =>
        st.id == s.streamer.id && st.twitch.exists(_.userId.toLowerCase == s.userId.toLowerCase)
      } map { st => s.copy(streamer = st) }
    }

  def keepYouTube(
      prev: List[Stream.YouTube.Stream],
      streamers: List[Streamer],
  ): List[Stream.YouTube.Stream] =
    prev flatMap { s =>
      streamers.find { st =>
        st.id == s.streamer.id && st.youTube.exists(_.channelId == s.channelId)
      } map { st => s.copy(streamer = st) }
    }
}
