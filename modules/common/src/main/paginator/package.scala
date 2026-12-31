package lila.common

import cats.Functor

package object paginator {

  implicit val LilaPaginatorFunctor: Functor[Paginator] = new Functor[Paginator] {
    def map[A, B](p: Paginator[A])(f: A => B) =
      p mapResults f
  }
}
