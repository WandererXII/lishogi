package lila.api

import java.net.InetSocketAddress
import scala.concurrent.Await
import scala.concurrent.duration._

import play.api.libs.ws.ahc.AhcWSClient

import akka.actor.ActorSystem
import akka.stream.Materializer
import com.sun.net.httpserver.HttpServer
import org.specs2.mutable.Specification
import org.specs2.specification.AfterAll

import shogi.format.Initial
import shogi.format.kif.Kif

class RealPlayerCaseTest extends Specification with AfterAll {

  sequential

  implicit private val system: ActorSystem                   = ActorSystem("realPlayerCase")
  implicit private val ec: scala.concurrent.ExecutionContext = system.dispatcher
  private val ws                                             = AhcWSClient()(Materializer(system))
  private val api = new RealPlayerApi(new lila.memo.CacheApi(play.api.Mode.Test), ws) {
    override private[api] def isPublic(address: java.net.InetAddress) = true
  }

  private val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
  server.createContext(
    "/players.txt",
    ex => {
      val body = "YoBot_V2;Taro Yamada;2100\nGoteUser;Hanako Sato\n".getBytes("UTF-8")
      ex.getResponseHeaders.add("Content-Type", "text/plain; charset=utf-8")
      ex.sendResponseHeaders(200, body.length.toLong)
      ex.getResponseBody.write(body)
      ex.close()
    },
  )
  server.start()

  override def afterAll(): Unit = {
    server.stop(0)
    ws.close()
    Await.ready(system.terminate(), 10.seconds)
    ()
  }

  "players file" should {
    "match user ids whatever the letter case" in {
      val url  = s"http://127.0.0.1:${server.getAddress.getPort}/players.txt"
      val rps  = Await.result(api(url), 10.seconds)
      val game = ApiTestGames.make("yobot_v2", "goteuser")
      val kif  = Kif(Nil, None, shogi.variant.Standard, Initial.empty, shogi.format.Tags.empty)
      val tags = rps.map(_.update(game, kif).tags)
      (tags.flatMap(_(_.Sente)) must beSome("Taro Yamada")) and
        (tags.flatMap(_(_.Gote)) must beSome("Hanako Sato"))
    }
  }
}
