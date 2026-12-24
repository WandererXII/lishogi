package lila.api

import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import scala.concurrent.blocking
import scala.concurrent.duration._

import play.api.libs.ws.WSClient
import play.api.libs.ws.WSResponse
import play.shaded.ahc.org.asynchttpclient.util.HttpUtils

import akka.stream.scaladsl.Sink
import akka.util.ByteString

import shogi.format.Notation
import shogi.format.Tag
import shogi.format.Tags

import lila.user.User

class RealPlayerApi(
    cacheApi: lila.memo.CacheApi,
    ws: WSClient,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  private val maxBytes     = 1024 * 1024
  private val maxRedirects = 3

  def apply(url: String): Fu[Option[RealPlayers]] = cache get url

  private[api] def isPublic(address: InetAddress): Boolean = {
    val bytes = address.getAddress.map(_ & 0xff)
    address match {
      case _: Inet4Address =>
        !address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isLinkLocalAddress &&
        !address.isSiteLocalAddress &&
        bytes(0) != 0 && bytes(0) < 224 &&               // "this" network, multicast and reserved
        !(bytes(0) == 100 && (bytes(1) & 0xc0) == 64) && // carrier-grade NAT
        !(bytes(0) == 198 && (bytes(1) & 0xfe) == 18)    // benchmarking
      case _ =>
        // global unicast only, without 6to4, which embeds IPv4 addresses
        (bytes(0) & 0xe0) == 0x20 && !(bytes(0) == 0x20 && bytes(1) == 0x02)
    }
  }

  private def isAllowed(uri: URI): Fu[Boolean] =
    if (
      Option(uri.getHost).isEmpty || !Set("http", "https")(
        ~Option(uri.getScheme).map(_.toLowerCase),
      )
    )
      fuFalse
    else
      scala.concurrent.Future {
        blocking(InetAddress.getAllByName(uri.getHost)).forall(isPublic)
      }

  // redirects are followed here, so that every address is checked
  private def fetch(uri: URI, redirects: Int = maxRedirects): Fu[Option[WSResponse]] =
    isAllowed(uri) flatMap {
      _ ?? {
        ws.url(uri.toString)
          .withFollowRedirects(false)
          .withRequestTimeout(3.seconds)
          .stream()
          .flatMap { res =>
            res.header("Location") match {
              case Some(location) if res.status / 100 == 3 =>
                discard(res)
                (redirects > 0) ?? fetch(uri resolve location, redirects - 1)
              case _ => fuccess(res.some)
            }
          }
      }
    }

  private def discard(res: WSResponse): Unit =
    res.bodyAsSource.runWith(Sink.cancelled).unit

  private def readBody(res: WSResponse): Fu[String] = {
    val charset = Option(HttpUtils.extractContentTypeCharsetAttribute(res.contentType))
    res.bodyAsSource
      .limitWeighted(maxBytes.toLong)(_.size.toLong)
      .runFold(ByteString.empty)(_ ++ _)
      .map(_.decodeString(charset | StandardCharsets.ISO_8859_1))
  }

  private val cache = cacheApi[String, Option[RealPlayers]](4, "api.realPlayer") {
    _.expireAfterAccess(10 seconds)
      .buildAsyncFuture { url =>
        // a malformed url throws while the request is built: turn it into a failed future
        fuccess(url)
          .flatMap { u => fetch(new URI(u)) }
          .flatMap {
            _ ?? { res =>
              val valid = res.status == 200 && res.contentType.startsWith("text/plain")
              if (valid) readBody(res) dmap some
              else {
                discard(res)
                fuccess(none)
              }
            }
          }
          .map {
            _ map { body =>
              RealPlayers {
                body.linesIterator
                  .take(9999)
                  .toList
                  .flatMap { line =>
                    line.split(';').map(_.trim) match {
                      case Array(id, name, rating) =>
                        Some(
                          User.normalize(id) -> RealPlayer(
                            name.some.filter(_.nonEmpty),
                            rating.toIntOption,
                          ),
                        )
                      case Array(id, name) =>
                        Some(User.normalize(id) -> RealPlayer(name.some.filter(_.nonEmpty), none))
                      case _ => none
                    }
                  }
                  .toMap
              }
            }
          }
          .nevermind
      }
  }
}

case class RealPlayers(players: Map[User.ID, RealPlayer]) {

  def update(game: lila.game.Game, notation: Notation) =
    notation withTags (
      notation.tags ++ Tags {
        game.players.flatMap { player =>
          player.userId.flatMap(players.get) ?? { rp =>
            List(
              rp.name.map { name => Tag(player.color.fold(Tag.Sente, Tag.Gote), name) },
              rp.rating.map { rating =>
                Tag(player.color.fold(Tag.SenteElo, Tag.GoteElo), rating.toString)
              },
            ).flatten
          }
        }
      }
    )
}

case class RealPlayer(name: Option[String], rating: Option[Int])
