package lila.common
package paginator

abstract class AdapterLike[A](implicit ec: scala.concurrent.ExecutionContext) {

  /** Returns the total number of results.
    */
  def nbResults: Fu[Int]

  /** Results from this offset on are never requested.
    */
  def maxOffset: Int = Paginator.maxOffset

  /** Returns a slice of the results.
    *
    * @param offset
    *   The number of elements to skip, starting from zero
    * @param length
    *   The maximum number of elements to return
    */
  def slice(offset: Int, length: Int): Fu[Seq[A]]

  def map[B](f: A => B): AdapterLike[B] =
    new AdapterLike[B] {

      def nbResults = AdapterLike.this.nbResults

      override def maxOffset = AdapterLike.this.maxOffset

      def slice(offset: Int, length: Int) =
        AdapterLike.this.slice(offset, length) dmap { _ map f }
    }

  def mapFuture[B](f: A => Fu[B]): AdapterLike[B] =
    new AdapterLike[B] {

      def nbResults = AdapterLike.this.nbResults

      override def maxOffset = AdapterLike.this.maxOffset

      def slice(offset: Int, length: Int) =
        AdapterLike.this.slice(offset, length) flatMap { _.map(f).sequenceFu }
    }

  def mapFutureList[B](f: Seq[A] => Fu[Seq[B]]): AdapterLike[B] =
    new AdapterLike[B] {

      def nbResults = AdapterLike.this.nbResults

      override def maxOffset = AdapterLike.this.maxOffset

      def slice(offset: Int, length: Int) =
        AdapterLike.this.slice(offset, length) flatMap f
    }
}
