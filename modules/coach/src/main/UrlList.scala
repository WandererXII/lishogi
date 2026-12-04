package lila.coach

object UrlList {

  object youtube {

    val max = 6

    case class Url(value: String) extends AnyVal

    def apply(text: String): List[Url] =
      text.linesIterator.toList.view.map(_.trim).filter(_.nonEmpty) flatMap toUrl take max to List

    private val UrlRegex =
      """(?:youtube(?:-nocookie)?\.com/(?:watch\?(?:[^\s#]*&)?v=|embed/|shorts/|live/|v/)|youtu\.be/)([\w-]{11})(?![\w-])""".r.unanchored

    /*
     * https://www.youtube.com/watch?v=wEwoyYp_iw8
     * https://www.youtube.com/watch?feature=share&v=wEwoyYp_iw8
     * https://youtu.be/wEwoyYp_iw8
     * https://www.youtube.com/embed/wEwoyYp_iw8
     * https://www.youtube.com/shorts/wEwoyYp_iw8
     */
    private def toUrl(line: String): Option[Url] =
      line match {
        case UrlRegex(id) => Url(s"https://www.youtube.com/embed/$id").some
        case _            => none
      }
  }

  object youtubeChannel {

    private val ChannelRegex = """https?://(?:www\.|m\.)?youtube\.com(?:/[^\s"'<>]*)?""".r

    // only http(s) youtube.com URLs are accepted and rendered as the channel link
    def apply(url: String): Option[String] = Some(url.trim).filter(ChannelRegex.matches)
  }

  object study {

    val max = 6

    case class StudyId(value: String) extends AnyVal

    private val UrlRegex = """(?:lishogi\.org)/study/(\w{8})""".r.unanchored

    def apply(text: String): List[StudyId] =
      text.linesIterator.toList.view.map(_.trim).filter(_.nonEmpty) flatMap toId take max to List

    private def toId(line: String): Option[StudyId] =
      line match {
        case UrlRegex(id) => StudyId(id).some
        case _            => none
      }
  }
}
