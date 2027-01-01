package lila.common

import java.time.Instant

import play.api.i18n.Lang

case class Holiday(
    key: String,
    enMessage: String,
    jaMessage: String,
) {
  def trans(implicit lang: Lang) =
    if (lang.language == "ja") jaMessage else enMessage
}

object Holiday {

  val YearStart    = Holiday("year-start", "Happy New Year!", "明けましておめでとうございます")
  val Setsubun     = Holiday("setsubun", "Setsubun", "節分")
  val Hinamatsuri  = Holiday("hinamatsuri", "Hinamatsuri", "雛祭り")
  val ChildrensDay = Holiday("childrens-day", "Children's Day", "こどもの日")
  val Tanabata     = Holiday("tanabata", "Tanabata", "七夕")
  val Tsukimi      = Holiday("tsukimi", "Tsukimi", "月見")
  val Birthday     = Holiday("birthday", "Lishogi Birthday", "Lishogi誕生日")
  val Halloween    = Holiday("halloween", "Halloween", "ハロウィン")
  val ShogiDay     = Holiday("shogi-day", "Shogi Day", "将棋の日")
  val Christmas    = Holiday("christmas", "Merry Christmas!", "メリークリスマス！")
  val YearEnd      = Holiday("year-end", "Happy New Year!", "良いお年を")

  def find(date: Instant, zone: LilaTime.Zone = LilaTime.zone): Option[Holiday] =
    LilaTime.yearMonthDay(date, zone) match {
      case (_, 1, 1) =>
        YearStart.some

      case (2029 | 2033, 2, 2) =>
        Setsubun.some

      case (year, 2, 3) if year != 2029 && year != 2033 =>
        Setsubun.some

      case (_, 3, 3) =>
        Hinamatsuri.some

      case (_, 5, 5) =>
        ChildrensDay.some

      case (_, 7, 7) =>
        Tanabata.some

      // Tsukimi dates are listed up to 2030 only, extend in time
      case (2026, 9, 25) | (2027, 9, 15) | (2028, 10, 3) | (2029, 9, 22) | (2030, 9, 12) =>
        Tsukimi.some

      case (_, 9, 29) =>
        Birthday.some

      case (_, 10, 31) =>
        Halloween.some

      case (_, 11, 17) =>
        ShogiDay.some

      case (_, 12, 24) | (_, 12, 25) =>
        Christmas.some

      case (_, 12, 31) =>
        YearEnd.some

      case _ => none

    }

}
