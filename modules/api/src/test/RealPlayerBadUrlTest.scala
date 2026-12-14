package lila.api

import scala.concurrent.Await
import scala.concurrent.duration._
import scala.util.Try

import play.api.libs.ws.ahc.AhcWSClient

import akka.actor.ActorSystem
import akka.stream.Materializer
import org.specs2.mutable.Specification
import org.specs2.specification.AfterAll

class RealPlayerBadUrlTest extends Specification with AfterAll {

  sequential

  implicit private val system: ActorSystem                   = ActorSystem("realPlayerBadUrl")
  implicit private val ec: scala.concurrent.ExecutionContext = system.dispatcher
  private val ws                                             = AhcWSClient()(Materializer(system))
  private val api = new RealPlayerApi(new lila.memo.CacheApi(play.api.Mode.Test), ws)

  override def afterAll(): Unit = {
    ws.close()
    Await.ready(system.terminate(), 10.seconds)
    ()
  }

  "RealPlayerApi" should {
    "return None for malformed urls without throwing" in {
      foreach(List("foo", "https://", "gist.github.com/someone/abc", "")) { url =>
        val res = Try(Await.result(api(url), 10.seconds))
        res must beSuccessfulTry(Option.empty[RealPlayers])
      }
    }
  }
}
