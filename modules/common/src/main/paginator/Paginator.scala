package lila.common
package paginator

import cats.data.Validated

import lila.common.config.MaxPerPage

final class Paginator[A] private[paginator] (
    val currentPage: Int,
    val maxPerPage: MaxPerPage,
    /** Returns the results for the current page. The result is cached.
      */
    val currentPageResults: Seq[A],
    /** Returns the number of results. The result is cached.
      */
    val nbResults: Int,
    /** The last page that can be served, however many results there are.
      */
    maxPage: Int,
) {

  /** Returns the previous page, which is the last one when the current page is past it.
    */
  def previousPage: Option[Int] =
    (currentPage > 1) option (currentPage - 1).min(nbPages).max(1)

  /** Returns the next page.
    */
  def nextPage: Option[Int] = (currentPage < nbPages) option (currentPage + 1)

  /** Returns the number of reachable pages: pages past maxPage are never served.
    */
  def nbPages: Int =
    if (maxPerPage.value > 0) Paginator.pagesFor(nbResults, maxPerPage) min maxPage
    else 0

  /** Returns whether we have to paginate or not. This is true if the number of results is higher
    * than the max per page.
    */
  def hasToPaginate: Boolean = nbResults > maxPerPage.value

  /** Returns whether there is next page or not.
    */
  def hasNextPage: Boolean = nextPage.isDefined

  def withCurrentPageResults[B](newResults: Seq[B]): Paginator[B] =
    new Paginator(
      currentPage = currentPage,
      maxPerPage = maxPerPage,
      currentPageResults = newResults,
      nbResults = nbResults,
      maxPage = maxPage,
    )

  /** For callers that refuse pages past a limit: never link to those pages.
    */
  def withMaxPage(max: Int): Paginator[A] =
    new Paginator(
      currentPage = currentPage,
      maxPerPage = maxPerPage,
      currentPageResults = currentPageResults,
      nbResults = nbResults,
      maxPage = maxPage min max,
    )

  def mapResults[B](f: A => B): Paginator[B] =
    withCurrentPageResults(currentPageResults map f)

  def mapFutureResults[B](f: A => Fu[B])(implicit
      ec: scala.concurrent.ExecutionContext,
  ): Fu[Paginator[B]] =
    currentPageResults.map(f).sequenceFu dmap withCurrentPageResults
}

object Paginator {

  val maxOffset = 50_000

  def apply[A](
      adapter: AdapterLike[A],
      currentPage: Int,
      maxPerPage: MaxPerPage = MaxPerPage(10),
  )(implicit ec: scala.concurrent.ExecutionContext): Fu[Paginator[A]] =
    validate(adapter, currentPage, maxPerPage) orElse
      validate(adapter, 1, maxPerPage) getOrElse
      fuccess(empty[A])

  def empty[A]: Paginator[A] = new Paginator(0, MaxPerPage(0), Nil, 0, 0)

  private def pagesFor(nbResults: Int, maxPerPage: MaxPerPage): Int =
    (nbResults + maxPerPage.value - 1) / maxPerPage.value

  def fromResults[A](
      currentPageResults: Seq[A],
      nbResults: Int,
      currentPage: Int,
      maxPerPage: MaxPerPage,
  ): Paginator[A] =
    new Paginator(
      currentPage = currentPage,
      maxPerPage = maxPerPage,
      currentPageResults = currentPageResults,
      nbResults = nbResults,
      maxPage = if (maxPerPage.value > 0) pagesFor(maxOffset, maxPerPage) else 0,
    )

  def validate[A](
      adapter: AdapterLike[A],
      currentPage: Int = 1,
      maxPerPage: MaxPerPage = MaxPerPage(10),
  )(implicit ec: scala.concurrent.ExecutionContext): Validated[String, Fu[Paginator[A]]] =
    if (currentPage < 1) Validated.invalid("Current page must be greater than zero")
    else if (maxPerPage.value <= 0) Validated.invalid("Max per page must be greater than zero")
    else
      Validated.valid(
        for {
          results   <- sliceOf(adapter, currentPage, maxPerPage)
          nbResults <- adapter.nbResults
        } yield new Paginator(
          currentPage,
          maxPerPage,
          results,
          nbResults,
          maxPage = pagesFor(adapter.maxOffset, maxPerPage),
        ),
      )

  private[paginator] def sliceOf[A](
      adapter: AdapterLike[A],
      currentPage: Int,
      maxPerPage: MaxPerPage,
  ): Fu[Seq[A]] = {
    val offset = (currentPage - 1).toLong * maxPerPage.value
    if (offset >= adapter.maxOffset) fuccess(Nil)
    else adapter.slice(offset.toInt, maxPerPage.value min (adapter.maxOffset - offset.toInt))
  }
}
