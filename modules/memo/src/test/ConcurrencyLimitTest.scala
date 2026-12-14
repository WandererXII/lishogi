package lila.memo

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.Await
import scala.concurrent.ExecutionContext
import scala.concurrent.Future
import scala.concurrent.Promise
import scala.concurrent.duration._
import scala.util.Try

import play.api.mvc.Results.Ok

import akka.actor.ActorSystem
import akka.stream.scaladsl._
import akka.testkit.TestKit
import org.specs2.mutable.SpecificationLike
import org.specs2.specification.AfterAll

class ConcurrencyLimitTest extends TestKit(ActorSystem()) with SpecificationLike with AfterAll {

  sequential

  private val pool                  = Executors.newFixedThreadPool(16)
  implicit val ec: ExecutionContext = ExecutionContext.fromExecutor(pool)

  override def afterAll(): Unit = {
    pool.shutdown()
    TestKit.shutdownActorSystem(system)
  }

  private def mk(max: Int = 1, ttl: FiniteDuration = 1.hour) =
    new ConcurrencyLimit[String](name = "test", key = "test", ttl = ttl, maxConcurrency = max)

  private def await[A](f: Future[A]): A = Await.result(f, 5.seconds)

  private def waitUntil(cond: => Boolean): Boolean = {
    val deadline = System.nanoTime + 3.seconds.toNanos
    var ok       = cond
    while (!ok && System.nanoTime < deadline) {
      Thread.sleep(5)
      ok = cond
    }
    ok
  }

  // a stream that stays open until `finish` or `fail`
  private class Probe {
    val gate                     = Promise[Int]()
    var done: Future[Any]        = Future.unit
    def source: Source[Int, _]   = Source.future(gate.future)
    def run(src: Source[Int, _]) = done = src.runWith(Sink.ignore)
    def finish(): Unit           = { gate.trySuccess(1); await(done); () }
    def fail(): Unit             = { gate.tryFailure(new Exception("boom")); Try(await(done)); () }
  }

  // calls apply and runs the source if accepted
  private def open(limit: ConcurrencyLimit[String], k: String): Option[Probe] = {
    val probe = new Probe
    var ran   = false
    limit[Int](k)(probe.source) { src =>
      ran = true
      probe.run(src)
      Ok("ok")
    }
    if (ran) Some(probe) else None
  }
  private def openOk(limit: ConcurrencyLimit[String], k: String = "k"): Probe =
    open(limit, k) getOrElse sys.error("refused")

  // refused with a 429 that never touched makeSource nor makeResult
  private def refused(limit: ConcurrencyLimit[String], k: String = "k"): Boolean = {
    var touched = false
    val res = limit[Int](k) { touched = true; Source.empty[Int] } { _ =>
      touched = true
      Ok("ok")
    }
    !touched && res.header.status == 429
  }

  private def free(limit: ConcurrencyLimit[String], k: String = "k"): Boolean =
    limit.compose[Int](k)(Some(Source.empty[Int])).isDefined

  "ConcurrencyLimit" should {

    "accept exactly max streams per key, then refuse with limitedDefault(max)" in {
      foreach(List(1, 2)) { max =>
        val l = mk(max = max)
        val p = (1 to max).map(_ => openOk(l))
        refused(l) must beTrue
        l[Int]("k")(Source.empty[Int])(_ => Ok("ok")).body must_==
          ConcurrencyLimit.limitedDefault(max).body
        val other = open(l, "other")
        other must beSome
        (p ++ other).foreach(_.finish())
        ok
      }
    }

    "release the slot when the stream completes" in {
      val l = mk()
      openOk(l).finish()
      waitUntil(free(l)) must beTrue
    }

    "release the slot when the stream fails" in {
      val l = mk()
      val p = openOk(l)
      free(l) must beFalse
      p.fail()
      waitUntil(free(l)) must beTrue
    }

    "release the slot when downstream cancels" in {
      val l = mk()
      val p = new Probe
      l[Int]("k")(p.source) { src =>
        src.runWith(Sink.cancelled[Int])
        Ok("ok")
      }
      waitUntil(free(l)) must beTrue
    }

    "never start more than max streams from a parallel burst" in {
      val l       = mk(max = 2)
      val started = new AtomicInteger(0)
      val start   = new CountDownLatch(1)
      val probes = (1 to 32).map { _ =>
        Future {
          start.await()
          val p = new Probe
          l[Int]("k")(p.source) { src =>
            started.incrementAndGet()
            p.run(src)
            Ok("ok")
          }
          p
        }
      }
      start.countDown()
      val ps = await(Future.sequence(probes))
      started.get must_== 2
      ps.foreach(_.finish())
      ok
    }

    "release the IP slot at once when the user limiter refuses" in {
      // same pattern as Api.GlobalConcurrencyLimitPerIpAndUserOption
      val ip   = mk(max = 2)
      val user = mk(max = 1)
      def openBoth(): Option[Probe] = {
        val p = new Probe
        ip.compose[Int]("ip")(user.compose[Int]("u")(Some(p.source))) map { src =>
          p.run(src)
          p
        }
      }
      val p = openBoth()
      p must beSome
      openBoth() must beNone
      openBoth() must beNone
      // the IP limiter still has its second slot
      openOk(ip, "ip").finish()
      p.foreach(_.finish())
      waitUntil(free(ip, "ip") && free(user, "u")) must beTrue
    }

    "free a slot leaked by a never-run source after the ttl" in {
      val l = mk(ttl = 200.millis)
      l[Int]("k")(Source.single(1))(_ => Ok("never run"))
      refused(l) must beTrue
      waitUntil(free(l)) must beTrue
    }
    "release the slot when makeSource throws" in {
      val l = mk()
      Try(l[Int]("k")(throw new IllegalArgumentException("bad url"))(_ => Ok("ok")))
      l[Int]("k")(Source.empty[Int])(_ => Ok("ok")).header.status must_== 200
    }
  }
}
