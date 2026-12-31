package lila.tournament

import scala.concurrent.duration._

import lila.common.paginator._
import lila.db.dsl._
import lila.db.paginator.Adapter
import lila.i18n.I18nKey
import lila.i18n.{ I18nKeys => trans }
import lila.memo.CacheApi._

final class TournamentPager(
    repo: TournamentRepo,
    cacheApi: lila.memo.CacheApi,
)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  private val maxPerPage = lila.common.config.MaxPerPage(16)

  import BSONHandlers.tournamentHandler

  def enterable(order: TournamentPager.Order, page: Int) =
    order match {
      case TournamentPager.Order.Hot =>
        Paginator(
          adapter = new AdapterLike[Tournament] {
            def nbResults = Featured.get.map(_.length)
            def slice(offset: Int, length: Int) =
              Featured.get.map(_.slice(offset, offset + length))
          },
          currentPage = page,
          maxPerPage = maxPerPage,
        )
      case _ =>
        Paginator(
          adapter = new Adapter[Tournament](
            collection = repo.coll,
            selector = $doc("status" $lt Status.Finished.id) ++ selector(order),
            projection = none,
            sort = sort(order, finished = false),
            hint = none,
          ),
          currentPage = page,
          maxPerPage = maxPerPage,
        )
    }

  def finished(order: TournamentPager.Order, page: Int) =
    Paginator(
      adapter = new Adapter[Tournament](
        collection = repo.coll,
        selector = $doc("status" -> Status.Finished.id) ++ selector(order),
        projection = none,
        sort = sort(order, finished = true),
        hint = none,
      ),
      currentPage = page,
      maxPerPage = maxPerPage,
    )

  private def selector(order: TournamentPager.Order) =
    order match {
      case TournamentPager.Order.Created =>
        $doc("schedule" $exists false)
      case TournamentPager.Order.Lishogi =>
        $doc("schedule" $exists true)
      case _ => $empty
    }

  private def sort(order: TournamentPager.Order, finished: Boolean) =
    order match {
      case TournamentPager.Order.Popular => $sort desc "nbPlayers"
      case TournamentPager.Order.Created => $sort desc "createdAt"
      case _ => if (finished) ($sort desc "startsAt") else ($sort asc "startsAt")
    }

  object Featured {
    private val max = 128

    // tournaments can end while cached
    def get = featuredCache.getUnit.dmap(_.filterNot(Hotness.isOver))

    private def featured = repo.enterable.map { tours =>
      Hotness.sort(tours.filterNot(t => Hotness.isOver(t) || Hotness.isDead(t))) take max
    }

    // With little traffic a refresh alone would serve the first visitor very old data,
    // expiration makes them wait for the (cheap) query instead
    private val featuredCache = cacheApi.unit[List[Tournament]] {
      _.refreshAfterWrite(1 minute)
        .expireAfterWrite(5 minutes)
        .buildAsyncFuture(_ => featured)
    }
  }

}

object TournamentPager {
  sealed abstract class Order(val key: String, val name: I18nKey)

  object Order {
    case object Hot     extends Order("hot", trans.study.hot)
    case object Started extends Order("started", trans.dateStartedNewest)
    case object Created extends Order("created", trans.study.dateAddedNewest)
    case object Popular extends Order("popular", trans.study.mostPopular)
    case object Lishogi extends Order("lishogi", trans.lishogiTournaments)

    val all       = List(Hot, Started, Created, Popular, Lishogi)
    val allButHot = all.filterNot(_ == Hot)
    private val byKey: Map[String, Order] = all.map { o =>
      o.key -> o
    }.toMap
    def apply(key: String, fallback: Order): Order = byKey.getOrElse(key, fallback)
  }
}
