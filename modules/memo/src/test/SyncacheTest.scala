package lila.memo

import scala.concurrent.Await
import scala.concurrent.ExecutionContext
import scala.concurrent.Future
import scala.concurrent.duration._

import akka.actor.ActorSystem
import akka.testkit.TestKit
import org.specs2.mutable.SpecificationLike
import org.specs2.specification.AfterAll

class SyncacheTest extends TestKit(ActorSystem()) with SpecificationLike with AfterAll {

  override def afterAll(): Unit = TestKit.shutdownActorSystem(system)

  implicit val ec: ExecutionContext = system.dispatcher

  "syncache" should {
    "be thread safe" in {
      var computeCount = 0
      val cache = new Syncache[Int, String](
        name = "test",
        initialCapacity = 64,
        compute = s =>
          Future {
            computeCount += 1
            s"computed $s"
          },
        default = s => s"default $s",
        strategy = Syncache.AlwaysWait(1 second),
        lifetime = Syncache.ExpireAfterWrite(20 seconds),
      )
      val threads = 20
      val keys    = 50
      val fs = (1 to threads).map { _ =>
        Future {
          (1 to 5) foreach { _ =>
            (1 to keys) foreach { i =>
              cache.sync(i)
            }
          }
        }
      }
      Await.result(Future.sequence(fs), 20.seconds)
      computeCount must beEqualTo(keys)
    }
    "keep serving the old value during a refresh" in {
      val computeCount = new java.util.concurrent.atomic.AtomicInteger(0)
      val cache = new Syncache[Int, String](
        name = "test-refresh",
        initialCapacity = 4,
        compute = s =>
          Future {
            Thread.sleep(200)
            s"computed $s ${computeCount.incrementAndGet()}"
          },
        default = s => s"default $s",
        strategy = Syncache.NeverWait,
        lifetime = Syncache.RefreshAfterWrite(300 millis),
      )
      Await.result(cache.async(1), 2.seconds)
      val seen = (1 to 150).map { _ =>
        Thread.sleep(20)
        cache.sync(1)
      }
      (seen.count(_ startsWith "default"), computeCount.get > 3) must beEqualTo((0, true))
    }
    "keep the old value when a refresh fails" in {
      val computeCount = new java.util.concurrent.atomic.AtomicInteger(0)
      val cache = new Syncache[Int, String](
        name = "test-refresh-fail",
        initialCapacity = 4,
        compute = s =>
          if (computeCount.incrementAndGet() == 1) Future.successful(s"computed $s")
          else Future.failed(new Exception("boom")),
        default = s => s"default $s",
        strategy = Syncache.NeverWait,
        lifetime = Syncache.RefreshAfterWrite(100 millis),
      )
      Await.result(cache.async(1), 2.seconds)
      val seen = (1 to 50).map { _ =>
        Thread.sleep(20)
        cache.sync(1)
      }
      (seen.count(_ != "computed 1"), computeCount.get > 2) must beEqualTo((0, true))
    }
    "not cache a failed computation" in {
      val computeCount = new java.util.concurrent.atomic.AtomicInteger(0)
      val cache = new Syncache[Int, String](
        name = "test-load-fail",
        initialCapacity = 4,
        compute = s =>
          if (computeCount.incrementAndGet() == 1) Future.failed(new Exception("boom"))
          else Future.successful(s"computed $s"),
        default = s => s"default $s",
        strategy = Syncache.AlwaysWait(1 second),
        lifetime = Syncache.NoExpire,
      )
      val first = Await.result(cache.async(1), 2.seconds)
      Thread.sleep(50)
      (first, cache.sync(1)) must beEqualTo(("default 1", "computed 1"))
    }
  }
}
