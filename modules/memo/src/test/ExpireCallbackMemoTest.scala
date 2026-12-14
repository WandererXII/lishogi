package lila.memo

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import scala.concurrent.Await
import scala.concurrent.ExecutionContext
import scala.concurrent.Future
import scala.concurrent.duration._
import scala.jdk.CollectionConverters._

import akka.actor.ActorSystem
import akka.testkit.TestKit
import org.specs2.mutable.SpecificationLike
import org.specs2.specification.AfterAll

class ExpireCallbackMemoTest extends TestKit(ActorSystem()) with SpecificationLike with AfterAll {

  override def afterAll(): Unit = TestKit.shutdownActorSystem(system)

  implicit val ec: ExecutionContext = system.dispatcher

  sequential

  // Caffeine's scheduler batches expirations, so a callback can come about a second late
  private def waitFor(cond: => Boolean): Boolean = {
    val deadline = System.nanoTime + 5.seconds.toNanos
    while (!cond && System.nanoTime < deadline) Thread.sleep(20)
    cond
  }

  "expire callback memo" should {
    "get returns true for a live key" in {
      val memo = new ExpireCallbackMemo(1.minute, _ => ())
      memo.get("a") must beFalse
      memo.put("a")
      memo.get("a") must beTrue
      memo.get("b") must beFalse
      memo.remove("a")
      memo.get("a") must beFalse
    }

    "expire and call back once" in {
      val calls = new ConcurrentLinkedQueue[String]
      val memo  = new ExpireCallbackMemo(100.millis, k => { calls.add(k); () })
      memo.put("a")
      waitFor(!calls.isEmpty) must beTrue
      memo.get("a") must beFalse
      Thread.sleep(1500)
      calls.asScala.toList must_== List("a")
    }

    "remove does not call back" in {
      val calls = new ConcurrentLinkedQueue[String]
      val memo  = new ExpireCallbackMemo(100.millis, k => { calls.add(k); () })
      memo.put("a")
      memo.remove("a")
      Thread.sleep(2500)
      calls.isEmpty must beTrue
    }

    "concurrent puts on one key expire once, after the last put" in {
      val calls = new ConcurrentLinkedQueue[String]
      val memo  = new ExpireCallbackMemo(200.millis, k => { calls.add(k); () })
      val pool  = Executors.newFixedThreadPool(8)
      val pec   = ExecutionContext.fromExecutor(pool)
      try {
        val start = System.currentTimeMillis
        val fs = (1 to 8).map { _ =>
          Future {
            while (System.currentTimeMillis - start < 500) {
              memo.put("k")
              Thread.sleep(0, 100000)
            }
          }(pec)
        }
        Await.result(Future.sequence(fs), 5.seconds)
        // still live right after the last put
        memo.get("k") must beTrue
        calls.isEmpty must beTrue // refreshing puts (REPLACED) never call back
        waitFor(!calls.isEmpty) must beTrue
        memo.get("k") must beFalse
        Thread.sleep(1500)
        calls.asScala.toList must_== List("k")
      } finally pool.shutdown()
    }
  }
}
