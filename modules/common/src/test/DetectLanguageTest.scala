package lila.common

import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import scala.concurrent.Await
import scala.concurrent.duration._

import play.api.i18n.Lang
import play.api.libs.ws.ahc.AhcWSClient

import akka.actor.ActorSystem
import akka.stream.Materializer
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.specs2.mutable.Specification
import org.specs2.specification.AfterAll

import lila.common.config.Secret

class DetectLanguageTest extends Specification with AfterAll {

  sequential

  implicit private val system: ActorSystem                   = ActorSystem("detectLanguage")
  implicit private val ec: scala.concurrent.ExecutionContext = system.dispatcher
  private val ws                                             = AhcWSClient()(Materializer(system))

  private val executor = Executors.newCachedThreadPool()
  private val server =
    HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)

  private def respond(path: String, status: Int, body: String) =
    server.createContext(
      path,
      (ex: HttpExchange) => {
        val bytes = body.getBytes("UTF-8")
        ex.sendResponseHeaders(status, bytes.length.toLong)
        ex.getResponseBody.write(bytes)
        ex.close()
      },
    )

  private def detections(isReliable: Boolean) =
    s"""{"data":{"detections":[{"language":"ja","confidence":9.5,"isReliable":$isReliable}]}}"""

  respond("/ok", 200, detections(isReliable = true))
  respond("/unreliable", 200, detections(isReliable = false))
  respond("/json-error", 402, """{"error":{"code":2,"message":"quota"}}""")
  respond("/html-error", 503, "<html></html>")
  // never answers
  server.createContext("/hang", (_: HttpExchange) => ())
  server.setExecutor(executor)
  server.start()

  override def afterAll(): Unit = {
    ws.close()
    server.stop(0)
    executor.shutdownNow()
    Await.ready(system.terminate(), 10.seconds)
    ()
  }

  private def api(path: String) =
    new DetectLanguage(
      ws,
      new DetectLanguage.Config(
        s"http://${server.getAddress.getAddress.getHostAddress}:${server.getAddress.getPort}$path",
        Secret("key"),
      ),
    )

  private def await(fu: Fu[Option[Lang]]) = Await.result(fu, 6.seconds)

  "DetectLanguage" should {
    "detect" in {
      await(api("/ok")("text")) must beSome(Lang("ja"))
      await(api("/ok").ifAvailable("text")) must beSome(Lang("ja"))
    }
    "return none when unreliable" in {
      await(api("/unreliable")("text")) must beNone
    }
    "fall back when the service fails or hangs" in {
      foreach(List("/json-error", "/html-error", "/hang")) { path =>
        await(api(path)("text")) must beSome(Lang("en"))
        await(api(path).ifAvailable("text")) must beNone
      }
    }
  }
}
