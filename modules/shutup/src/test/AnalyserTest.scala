package lila.shutup

import org.specs2.mutable._

class AnalyserTest extends Specification {

  private def find(t: String)  = Analyser(t).badWords
  private def dirty(t: String) = Analyser(t).dirty
  private def ratio(t: String) = Analyser(t).ratio

  "detector" should {
    "find one bad word" in {
      find("fuck") must_== List("fuck")
      find("fuck!") must_== List("fuck")
      find("well fuck me") must_== List("fuck")
    }
    "find many bad words" in {
      find("fucked that shit") must_== List("fucked", "shit")
      find("Beat them cunting nigger faggots with a communist dick") must_==
        List("cunting", "nigger", "faggots", "dick")
    }
    "find no bad words" in {
      find("") must_== Nil
      find("hello there") must_== Nil
      find(
        "A sonnet is a poetic form which originated in Italy; Giacomo Da Lentini is credited with its invention.",
      ) must_== Nil
      find("computer analysis") must_== Nil
    }
    "find badly spelled words" in {
      find("fuk") must_== List("fuk")
      find("well fuk me") must_== List("fuk")
      find("foo ashole bar fukd") must_== List("ashole", "fukd")
    }
    "find variants" in {
      find("cunt kunt cunting kawa kunting") must_== List("cunt", "kunt", "cunting", "kunting")
      find("ass as ashole") must_== List("ass", "ashole")
    }
    "find plurals" in {
      find("asses cunts kunts cuntings kawas kuntings") must_== List(
        "asses",
        "cunts",
        "kunts",
        "cuntings",
        "kuntings",
      )
    }
    "find phrases" in {
      find("I think you suck") must_== List("you suck")
      find("you should suck my") must_== List("suck my")
    }
    "50 shades of fuck" in {
      find("fuck fffuuk fektard feak fak phuk") must_== List(
        "fuck",
        "fffuuk",
        "fektard",
        "fak",
        "phuk",
      )
    }
    "compute ratio" in {
      ratio("fuck that shit") must_== 2d / 3
      ratio("Beat them cunting nigger faggots with a communist dick") must_== 4d / 9
      ratio("hello there") must_== 0d
      ratio("") must_== 0d
    }
    "shogibot variations" in {
      find("foo shogibot bar") must_== List("shogibot")
      find("foo shogi-bot bar") must_== List("shogi-bot")
      find("foo shogi_bot bar") must_== List("shogi_bot")
      find("foo shogi-bot.com bar") must_== List("shogi-bot.com")
      find("foo shogi_bot_com bar") must_== List("shogi_bot_com")
      find("foo shogibotcom bar") must_== List("shogibotcom")
      find("foo http://shogi-bot.com bar") must_== List("shogi-bot.com")
    }
    "russian chars" in {
      find("sеx") must_== List("sex")
    }
    "russian" in {
      find("сука пизда") must_== List("сука", "пизда")
    }
    "japanese" in {
      find("ばか") must_== List("ばか")
      find("ばーか") must_== List("ばーか")
      find("ばか?") must_== List("ばか")
      find("ばか？") must_== List("ばか")
      find("しね") must_== List("しね")
      find("しねよ") must_== List("しねよ")
      find("よわすぎ") must_== List("よわすぎ")
      find("よわすぎる") must_== List("よわすぎる")
      find("よわすぎだろ") must_== List("よわすぎだろ")
    }
  }
  "dirty" should {
    "prod msg" in {
      dirty(
        """Hello fucking arab. It's morning here I am getting ready to fuck your smelly mom and sister together today. Just wanna inform you ;)""",
      ) must beTrue
      dirty("fuck") must beTrue
    }
    "russian" in {
      dirty("""сука""") must beTrue
      dirty("""Привет""") must beFalse
    }
    "japanese" in {
      dirty("""ばか""") must beTrue
      dirty("""名ばかり""") must beFalse
      dirty("""ばかり""") must beFalse
      dirty("""四月ばか""") must beFalse
      dirty("""ちんちんちん""") must beFalse
    }
    "japanese with full-width spacing and punctuation" in {
      find("ばか しね") must_== List("ばか", "しね")
      find("ばか　しね") must_== List("ばか", "しね")
      find("お前　ばか　だな") must_== List("ばか")
      find("ばか，しね") must_== List("ばか", "しね")
      find("ばか(笑)") must_== List("ばか")
      find("「ばか」") must_== List("ばか")
      find("ばかｗｗｗ") must_== List("ばか")
      find("ばか…") must_== List("ばか")
      dirty("名ばかり　です") must beFalse
      dirty("それ　ばかり") must beFalse
      dirty("四月ばか　です") must beFalse
    }
    "russian with unicode spaces" in {
      find("ты сука") must_== List("сука")
      find("ты　сука") must_== List("сука")
      dirty("Привет друг") must beFalse
    }
    "turkish words ending in non-ascii letters" in {
      find("sen gerizekalı mısın") must_== List("gerizekalı")
      find("piç herif") must_== List("piç")
      find("ananın amı") must_== List("ananın amı")
      find("piçlik") must_== List("piçlik")
    }
    "ascii words followed by accented letters" in {
      dirty("o vagão chegou") must beFalse
      dirty("vagó por la calle") must beFalse
      dirty("j'ai pigé") must beFalse
      find("vag pig") must_== List("vag", "pig")
      find("お前fuckだ") must_== List("fuck")
    }
    "russian sos" in {
      find("соси отсоси сосать") must_== List("соси", "отсоси", "сосать")
    }
    "cyrillic en as latin h" in {
      find("\u041dITLER") must_== List("hitler")
      find("s\u043dit") must_== List("shit")
      dirty("\u041dа\u043dа") must beFalse
      dirty("он не хочет") must beFalse
    }
    "kill and hope phrases" in {
      dirty("kill yourself") must beTrue
      dirty("go kill your family") must beTrue
      dirty("hang urself") must beTrue
      dirty("hope you die") must beTrue
      dirty("hope u and your family burn") must beTrue
      dirty("i hope you and your family die") must beTrue
      dirty("hope you are well") must beFalse
      dirty("i hope your day goes well") must beFalse
      dirty("skill yourself up") must beFalse
    }
    "long repeated phrases are flagged without throwing" in {
      dirty("kill " + "your self and " * 5000) must beTrue
      dirty("hope " + "u and " * 5000 + "die") must beTrue
      dirty("hope " + "u and " * 5000 + "x") must beFalse
    }
  }
}
