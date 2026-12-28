package lila.memo

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.Await
import scala.concurrent.ExecutionContext
import scala.concurrent.Future
import scala.concurrent.Promise
import scala.concurrent.duration._

import play.api.mvc.Results.Ok
import play.api.mvc.Results.TooManyRequests

import akka.actor.ActorSystem
import akka.testkit.TestKit
import org.specs2.mutable.SpecificationLike
import org.specs2.specification.AfterAll

class LimitersRaceTest extends TestKit(ActorSystem()) with SpecificationLike with AfterAll {

  sequential

  private val pool                  = Executors.newFixedThreadPool(32)
  implicit val ec: ExecutionContext = ExecutionContext.fromExecutor(pool)

  override def afterAll(): Unit = {
    pool.shutdown()
    TestKit.shutdownActorSystem(system)
  }

  private val n      = 200
  private val rounds = 30

  private def retryUntil(ok: => Boolean): Boolean = {
    val deadline = System.nanoTime + 3.seconds.toNanos
    var accepted = ok
    while (!accepted && System.nanoTime < deadline) {
      Thread.sleep(20)
      accepted = ok
    }
    accepted
  }

  private def accepts(limit: FutureConcurrencyLimit[String]) =
    Await
      .result(
        limit("k", Future.successful(TooManyRequests))(Future.successful(Ok("ok"))),
        1.second,
      )
      .header
      .status == 200

  // runs n copies of `f` at once and returns their results
  private def burst[A](f: => A): Seq[A] = {
    val latch = new CountDownLatch(1)
    val fs    = (1 to n).map(_ => Future { latch.await(); f })
    latch.countDown()
    Await.result(Future.sequence(fs), 20.seconds)
  }

  "RateLimit" should {
    "accept exactly credits under a burst" in {
      (1 to rounds).forall { _ =>
        val rl = new RateLimit[String](credits = 5, duration = 1.hour, key = "test", log = false)
        burst(rl("k")(true)(false)).count(identity) == 5
      } must beTrue
    }
    "never let a weighted charge exceed the credits" in {
      val rl = new RateLimit[String](credits = 5, duration = 1.hour, key = "test", log = false)
      Seq(rl("k", cost = 3)(true)(false), rl("k", cost = 3)(true)(false)) must_== Seq(true, false)
      // a charge larger than the whole window is rejected even on a fresh window
      val fresh = new RateLimit[String](credits = 5, duration = 1.hour, key = "test", log = false)
      fresh("other", cost = 6)(true)(false) must beFalse
      fresh("other", cost = 5)(true)(false) must beTrue
    }
    "accept exactly credits per rule in a composite" in {
      (1 to rounds).forall { _ =>
        val rl = RateLimit.composite[String]("test", log = false)(
          ("a", 7, 1.hour),
          ("b", 3, 1.hour),
        )
        burst(rl("k")(true)(false)).count(identity) == 3
      } must beTrue
    }
  }

  "FutureConcurrencyLimit" should {
    "never run more than maxConcurrency at once" in {
      (1 to rounds).forall { _ =>
        val limit =
          new FutureConcurrencyLimit[String](key = "test", ttl = 1.hour, maxConcurrency = 2)
        val running = new AtomicInteger(0)
        val maxSeen = new AtomicInteger(0)
        val gate    = Promise[Unit]()
        val started = burst {
          limit("k", Future.successful(TooManyRequests)) {
            val r = running.incrementAndGet()
            maxSeen.accumulateAndGet(r, math.max)
            gate.future.map { _ => running.decrementAndGet(); Ok("ok") }
          }
        }
        gate.success(())
        val results = Await.result(Future.sequence(started), 5.seconds)
        val nbOk    = results.count(_.header.status == 200)
        // after all finished, the slots are free again
        // (released in a callback that may run just after the results complete)
        maxSeen.get <= 2 && nbOk == 2 && retryUntil(accepts(limit))
      } must beTrue
    }
  }

  // a refused request must not reset the counter's ttl, which is what clears a leaked slot
  "refused requests" should {
    "not keep a leaked FutureConcurrencyLimit slot alive" in {
      val limit = new FutureConcurrencyLimit[String](key = "test", ttl = 300.millis)
      // leak: the op never completes
      limit("k", Future.successful(TooManyRequests))(Promise[play.api.mvc.Result]().future)
      retryUntil(accepts(limit)) must beTrue
    }
  }
}
