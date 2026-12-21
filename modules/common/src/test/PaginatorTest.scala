package lila.common
package paginator

import scala.concurrent.Await
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._

import org.specs2.mutable.Specification

import lila.common.config.MaxPerPage

class PaginatorTest extends Specification {

  private class RecordingAdapter(total: Int = 100) extends AdapterLike[Int] {
    var slices: List[(Int, Int)] = Nil
    def offsets                  = slices.map(_._1)
    def nbResults                = fuccess(total)
    def slice(offset: Int, length: Int) = {
      slices = (offset, length) :: slices
      fuccess((offset until (offset.toLong + length).min(total).toInt).toList)
    }
  }

  private def page(adapter: AdapterLike[Int], p: Int, perPage: Int = 10) =
    Await.result(Paginator(adapter, p, MaxPerPage(perPage)), 5.seconds)

  private val max = Paginator.maxOffset

  "paginator" should {
    "slice normal pages" in {
      val adapter = new RecordingAdapter
      val p       = page(adapter, 3)
      p.currentPageResults must_== (20 until 30).toList
      adapter.slices must_== List(20 -> 10)
      p.previousPage must beSome(2)
      p.nextPage must beSome(4)
      p.nbPages must_== 10
    }
    "serve an empty page past the last result" in {
      val p = page(new RecordingAdapter, 11)
      p.currentPageResults must beEmpty
      p.nextPage must beNone
    }
    "never pass a negative offset when page * perPage overflows" in {
      val adapter = new RecordingAdapter
      // (336109057 - 1) * 10 wraps to -933876736, as seen in prod logs
      val p = page(adapter, 336109057)
      adapter.offsets must_== Nil
      p.currentPageResults must beEmpty
      p.nbResults must_== 100
    }
    "fall back to page 1 for non-positive pages" in {
      val adapter = new RecordingAdapter
      page(adapter, 0).currentPage must_== 1
      page(adapter, -5).currentPage must_== 1
      adapter.offsets must_== List(0, 0)
    }
    "return an empty paginator for non-positive maxPerPage" in {
      val adapter = new RecordingAdapter
      page(adapter, 1, perPage = 0).currentPageResults must beEmpty
      page(adapter, 3, perPage = -1).nbPages must_== 0
      adapter.offsets must_== Nil
    }
  }

  "paginator max offset" should {
    "serve the last page before the cap" in {
      val adapter = new RecordingAdapter(total = max * 2)
      val p       = page(adapter, max / 10)
      p.currentPageResults must_== (max - 10 until max).toList
      p.nextPage must beNone
    }
    "serve nothing from the cap on" in {
      val adapter = new RecordingAdapter(total = max * 2)
      page(adapter, max / 10 + 1).currentPageResults must beEmpty
      page(adapter, max).currentPageResults must beEmpty
      adapter.offsets must_== Nil
    }
    "clamp a page that straddles the cap" in {
      val adapter = new RecordingAdapter(total = max * 2)
      // 30 per page: page 1667 starts at 49980, only 20 results stay under the cap
      val p = page(adapter, 1667, perPage = 30)
      adapter.slices must_== List((max - 20) -> 20)
      p.currentPageResults must haveSize(20)
      p.nextPage must beNone
    }
    "count only reachable pages, but every result" in {
      val p = page(new RecordingAdapter(total = max * 2), 1)
      p.nbPages must_== max / 10
      p.nbResults must_== max * 2
    }
  }
}
