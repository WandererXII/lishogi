package lila

package object challenge extends PackageObject {

  private[challenge] def inTwoWeeks = lila.common.LilaTime.plusWeeks(nowInstant, 2)
}
