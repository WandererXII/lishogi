package lila.memo

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import scala.concurrent.Await
import scala.concurrent.ExecutionContext
import scala.concurrent.Future
import scala.concurrent.Promise
import scala.concurrent.duration._

import com.github.blemale.scaffeine.Scaffeine
import org.specs2.mutable.Specification

class BeafedAsyncUpdateTest extends Specification {

  sequential

  "BeafedAsync.update" should {
    "not lose concurrent updates on a loaded key" in {
      val pool                          = Executors.newFixedThreadPool(16)
      implicit val ec: ExecutionContext = ExecutionContext.fromExecutor(pool)
      try {
        (1 to 20).forall { _ =>
          val cache = Scaffeine().buildAsync[String, Int]()
          cache.put("k", Future.successful(5))
          val b     = new BeafedAsync(cache)
          val latch = new CountDownLatch(1)
          val fs = (1 to 1000).map { _ =>
            Future { latch.await(); b.update("k", _ + 1) }
          }
          latch.countDown()
          Await.result(Future.sequence(fs), 10.seconds)
          Await.result(cache.getIfPresent("k").get, 1.second) == 1005
        } must beTrue
      } finally pool.shutdown()
    }

    "drop a value that is still loading" in {
      val cache = Scaffeine().buildAsync[String, Int]()
      val p     = Promise[Int]()
      cache.put("k", p.future)
      new BeafedAsync(cache).update("k", _ + 1)
      p.success(3)
      cache.getIfPresent("k") must beNone
    }

    "do nothing on an absent (invalidated) key" in {
      val cache = Scaffeine().buildAsync[String, Int]()
      cache.put("k", Future.successful(1))
      val b = new BeafedAsync(cache)
      b.invalidate("k")
      b.update("k", _ + 1)
      cache.getIfPresent("k") must beNone
    }
  }
}
