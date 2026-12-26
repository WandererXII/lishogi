package lila.common

import play.api.http.HeaderNames
import play.api.mvc.RequestHeader
import play.api.routing.Router

object HTTPRequest {

  def isXhr(req: RequestHeader): Boolean =
    req.headers get "X-Requested-With" contains "XMLHttpRequest"

  def isSynchronousHttp(req: RequestHeader) = !isXhr(req)

  def isSafe(req: RequestHeader) =
    req.method == "GET" || req.method == "HEAD" || req.method == "OPTIONS"

  def isRedirectable(req: RequestHeader) = isSynchronousHttp(req) && isSafe(req)

  private val appOrigins = Set(
    "capacitor://localhost", // ios
    "ionic://localhost",     // ios
    "http://localhost",      // android
    "http://localhost:8080", // local dev
    "http://localhost:8100", // local dev
  )

  def appOrigin(req: RequestHeader) = origin(req) filter appOrigins

  def isApi(req: RequestHeader)      = req.path startsWith "/api/"
  def isApiOrApp(req: RequestHeader) = isApi(req) || appOrigin(req).isDefined

  def isAssets(req: RequestHeader) = req.path startsWith "/assets/"

  def userAgent(req: RequestHeader): Option[String] = req.headers get HeaderNames.USER_AGENT

  val isMobile = UaMatcher("""(?i)iphone|ipad|ipod|android.+mobile""")

  // chrome 96+, firefox 119+
  val isChrome96Plus   = UaMatcher("""Chrome/(?:\d{3,}|9[6-9])""")
  val isFirefox119Plus = UaMatcher("""Firefox/(?:119|1[2-9]\d|[2-9]\d\d)""")
  val isMobielBrowser  = UaMatcher("""(?i)iphone|ipad|ipod|android.+mobile""")
  def supportsCredentialless(req: RequestHeader) =
    isChrome96Plus(req) || (!isMobielBrowser(req) && isFirefox119Plus(req))

  def origin(req: RequestHeader): Option[String] = req.headers get HeaderNames.ORIGIN

  def referer(req: RequestHeader): Option[String] = req.headers get HeaderNames.REFERER

  def lastRemoteAddress(req: RequestHeader) =
    IpAddress {
      req.remoteAddress.split(", ").lastOption | req.remoteAddress
    }

  def sid(req: RequestHeader): Option[String] = req.session get LilaCookie.sessionId

  // the app keeps no cookies, but sends the random id of its installation
  private val mobileAppSri = """^Lishogi Mobile/\d\S* as:\S+ sri:([\w-]{12,64}=*)(?: .*)?$""".r

  // what an anonymous player proves to be the same with. Never to be shown to others
  def anonSecret(req: RequestHeader): Option[String] =
    userAgent(req) collect { case mobileAppSri(sri) => s"app:$sri" } orElse sid(req)

  val userSessionIdKey = "sessionId"

  def userSessionId(req: RequestHeader): Option[String] =
    req.session.get(userSessionIdKey) orElse req.headers.get(userSessionIdKey)

  private val isMobileApp = UaMatcher("""^Lishogi Mobile/\d""")

  // the user agent of the app has the names of the user and of the device, which can be anything
  def isCrawler(req: RequestHeader) = !isMobileApp(req) && matchesCrawler(req)

  private val matchesCrawler = UaMatcher {
    ("""(?i)googlebot|googlebot-mobile|googlebot-image|mediapartners-google|bingbot|slurp|java|wget|curl|commons-httpclient|python-urllib|libwww|httpunit|nutch|phpcrawl|msnbot|adidxbot|blekkobot|teoma|ia_archiver|gingercrawler|webmon|httrack|webcrawler|fast-webcrawler|fastenterprisecrawler|convera|biglotron|grub\.org|usinenouvellecrawler|antibot|netresearchserver|speedy|fluffy|jyxobot|bibnum\.bnf|findlink|exabot|gigabot|msrbot|seekbot|ngbot|panscient|yacybot|aisearchbot|ioi|ips-agent|tagoobot|mj12bot|dotbot|woriobot|yanga|buzzbot|mlbot|purebot|lingueebot|yandex\.com/bots|""" +
      """voyager|cyberpatrol|voilabot|baiduspider|citeseerxbot|spbot|twengabot|postrank|turnitinbot|scribdbot|page2rss|sitebot|linkdex|ezooms|dotbot|mail\.ru|discobot|zombie\.js|heritrix|findthatfile|europarchive\.org|nerdbynature\.bot|sistrixcrawler|ahrefsbot|aboundex|domaincrawler|wbsearchbot|summify|ccbot|edisterbot|seznambot|ec2linkfinder|gslfbot|aihitbot|intelium_bot|yeti|retrevopageanalyzer|lb-spider|sogou|lssbot|careerbot|wotbox|wocbot|ichiro|duckduckbot|lssrocketcrawler|drupact|webcompanycrawler|acoonbot|openindexspider|gnamgnamspider|web-archive-net\.com\.bot|backlinkcrawler|""" +
      """coccoc|integromedb|contentcrawlerspider|toplistbot|seokicks-robot|it2media-domain-crawler|ip-web-crawler\.com|siteexplorer\.info|elisabot|proximic|changedetection|blexbot|arabot|wesee:search|niki-bot|crystalsemanticsbot|rogerbot|360spider|psbot|interfaxscanbot|lipperheyseoservice|ccmetadatascaper|g00g1e\.net|grapeshotcrawler|urlappendbot|brainobot|fr-crawler|binlar|simplecrawler|simplecrawler|livelapbot|twitterbot|cxensebot|smtbot|facebookexternalhit|daumoa|sputnikimagebot|visionutils|yisouspider|parsijoobot|mediatoolkit\.com|semrushbot""")
  }

  case class UaMatcher(rStr: String) {
    private val regex = rStr.r

    def apply(req: RequestHeader): Boolean = userAgent(req) ?? { regex.find(_) }
  }

  def isShoginet(req: RequestHeader) = req.path startsWith "/shoginet/"

  def isHuman(req: RequestHeader) = !isCrawler(req) && !isShoginet(req)

  val isFacebookOrTwitterBot = UaMatcher("""(?i)facebookexternalhit/|twitterbot/""")

  private[this] val fileExtensionRegex = """\.(?<!^\.)[a-zA-Z0-9]{2,4}$""".r

  def hasFileExtension(req: RequestHeader) = fileExtensionRegex.find(req.path)

  def weirdUA(req: RequestHeader) = userAgent(req).fold(true)(_.sizeIs < 30)

  def print(req: RequestHeader) = s"${printReq(req)} ${printClient(req)}"

  def printReq(req: RequestHeader) = s"${req.method} ${req.domain}${req.uri}"

  def printClient(req: RequestHeader) =
    s"${lastRemoteAddress(req)} origin:${~origin(req)} referer:${~referer(req)} ua:${~userAgent(req)}"

  def bearer(req: RequestHeader): Option[Bearer] =
    req.headers.get(HeaderNames.AUTHORIZATION).flatMap { authorization =>
      val prefix = "Bearer "
      authorization.startsWith(prefix) option Bearer(authorization.stripPrefix(prefix))
    }

  def isOAuth(req: RequestHeader) = bearer(req).isDefined

  // only the routes marked with `+ mobile` in conf/routes take a token in place of the session
  def mobileBearer(req: RequestHeader): Option[Bearer] =
    bearer(req).filter { _ =>
      req.attrs.get(Router.Attrs.HandlerDef).exists(_.modifiers contains "mobile")
    }

  def accepts(req: RequestHeader): Option[String] = req.headers.get(HeaderNames.ACCEPT)

  def acceptsNdJson(req: RequestHeader) = accepts(req) contains "application/x-ndjson"
  def acceptsJson(req: RequestHeader) = accepts(req) exists { a =>
    a.startsWith("application/json") || a.startsWith("application/vnd.lishogi.")
  }

  // the website asks for application/vnd.lishogi
  def acceptsApiJson(req: RequestHeader) =
    isApi(req) || accepts(req).exists(_ startsWith "application/json")

  def isEventSource(req: RequestHeader): Boolean = accepts(req) contains "text/event-stream"

  def isProgrammatic(req: RequestHeader) =
    isXhr(req) || isShoginet(req) || isApi(req)

  def actionName(req: RequestHeader): String =
    req.attrs.get(Router.Attrs.HandlerDef).fold("NoHandler") { handler =>
      s"${handler.controller.drop(12)}.${handler.method}"
    }

  def clientName(req: RequestHeader) =
    if (isXhr(req)) "xhr"
    else if (isCrawler(req)) "crawler"
    else "browser"
}
