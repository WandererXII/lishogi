package lila.pref

import play.api.data.Forms._
import play.api.data._

import lila.common.Form.urlText

object PrefForm {

  type Change = Pref => Pref

  private type Parser = String => Option[Change]

  private def choice(choices: Seq[Int])(set: (Pref, Int) => Pref): Parser =
    _.toIntOption.filter(choices.contains) map { v => set(_, v) }

  private def bool(set: (Pref, Boolean) => Pref): Parser = {
    case "1" | "true"  => Some(set(_, true))
    case "0" | "false" => Some(set(_, false))
    case _             => none
  }

  private def boolInt(set: (Pref, Int) => Pref): Parser =
    bool((p, v) => set(p, if (v) 1 else 0))

  private def string(key: String, form: Form[String], field: String = "set"): (String, Parser) =
    key -> { v =>
      form.bind(Map(field -> v)).value map { valid => (p: Pref) => p.set(key, valid) | p }
    }

  // keys as in the json of the preferences
  private lazy val parsers: Map[String, Parser] = Map(
    "animation"          -> choice(Pref.Animation.choices)((p, v) => p.copy(animation = v)),
    "coords"             -> choice(Pref.Coords.choices)((p, v) => p.copy(coords = v)),
    "colorName"          -> choice(Pref.ColorName.choices)((p, v) => p.copy(colorName = v)),
    "clearHands"         -> bool((p, v) => p.copy(clearHands = v)),
    "handsBackground"    -> bool((p, v) => p.copy(handsBackground = v)),
    "highlightLastDests" -> bool((p, v) => p.copy(highlightLastDests = v)),
    "highlightCheck"     -> bool((p, v) => p.copy(highlightCheck = v)),
    "squareOverlay"      -> bool((p, v) => p.copy(squareOverlay = v)),
    "destination"        -> bool((p, v) => p.copy(destination = v)),
    "dropDestination"    -> bool((p, v) => p.copy(dropDestination = v)),
    "replay"             -> choice(Pref.Replay.choices)((p, v) => p.copy(replay = v)),
    "boardLayout"        -> choice(Pref.BoardLayout.choices)((p, v) => p.copy(boardLayout = v)),
    "zen"                -> boolInt((p, v) => p.copy(zen = v)),
    "noFlags"            -> boolInt((p, v) => p.copy(noFlags = v)),
    "noRanks"            -> boolInt((p, v) => p.copy(noRanks = v)),
    "resizeHandle"       -> choice(Pref.ResizeHandle.choices)((p, v) => p.copy(resizeHandle = v)),
    "moveEvent"          -> choice(Pref.MoveEvent.choices)((p, v) => p.copy(moveEvent = v)),
    "premove"            -> bool((p, v) => p.copy(premove = v)),
    "takeback"           -> choice(Pref.Takeback.choices)((p, v) => p.copy(takeback = v)),
    "submitMove"         -> choice(Pref.SubmitMove.choices)((p, v) => p.copy(submitMove = v)),
    "confirmResign"      -> boolInt((p, v) => p.copy(confirmResign = v)),
    "keyboardMove"       -> boolInt((p, v) => p.copy(keyboardMove = v)),
    "clockAudible"       -> choice(Pref.ClockAudible.choices)((p, v) => p.copy(clockAudible = v)),
    "clockTenths"        -> choice(Pref.ClockTenths.choices)((p, v) => p.copy(clockTenths = v)),
    "clockSound"         -> bool((p, v) => p.copy(clockSound = v)),
    "moretime"           -> choice(Pref.Moretime.choices)((p, v) => p.copy(moretime = v)),
    "follow"             -> bool((p, v) => p.copy(follow = v)),
    "challenge"          -> choice(Pref.Challenge.choices)((p, v) => p.copy(challenge = v)),
    "tourChallenge"      -> choice(Pref.Challenge.tourChoices)((p, v) => p.copy(tourChallenge = v)),
    "message"            -> choice(Pref.Message.choices)((p, v) => p.copy(message = v)),
    "studyInvite"        -> choice(Pref.StudyInvite.choices)((p, v) => p.copy(studyInvite = v)),
    "insightsShare"      -> bool((p, v) => p.copy(insightsShare = v)),
    string("theme", theme, field = "theme"),
    string("pieceSet", pieceSet),
    string("chuPieceSet", chuPieceSet),
    string("kyoPieceSet", kyoPieceSet),
    string("dobutsuPieceSet", dobutsuPieceSet),
    string("soundSet", soundSet),
    string("clockSoundSet", clockSoundSet),
    string("thickGrid", thickGrid, field = "thickGrid"),
    string("notation", notation, field = "notation"),
  )

  // Any number of preferences at once, the ones not sent keep their current value.
  // Unknown keys are ignored, an invalid value refuses the whole change.
  def changeOf(data: Map[String, String]): Either[String, Change] = {
    val parsed = data.toList.flatMap { case (key, value) =>
      parsers.get(key).map(parse => key -> parse(value))
    }
    val invalid = parsed.collect { case (key, None) => key }
    if (parsed.isEmpty) Left("No known preference")
    else if (invalid.nonEmpty) Left(s"Invalid value for ${invalid.sorted mkString ", "}")
    else Right(pref => parsed.flatMap(_._2).foldLeft(pref)((p, change) => change(p)))
  }

  val theme = Form(
    single(
      "theme" -> text.verifying(Theme contains _),
    ),
  )

  val pieceSet = Form(
    single(
      "set" -> text.verifying(PieceSet contains _).transform[String](PieceSet(_).key, identity),
    ),
  )

  val chuPieceSet = Form(
    single(
      "set" -> text
        .verifying(ChuPieceSet contains _)
        .transform[String](ChuPieceSet(_).key, identity),
    ),
  )

  val kyoPieceSet = Form(
    single(
      "set" -> text
        .verifying(KyoPieceSet contains _)
        .transform[String](KyoPieceSet(_).key, identity),
    ),
  )

  val dobutsuPieceSet = Form(
    single(
      "set" -> text
        .verifying(DobutsuPieceSet contains _)
        .transform[String](DobutsuPieceSet(_).key, identity),
    ),
  )

  val soundSet = Form(
    single(
      "set" -> text.verifying(SoundSet contains _).transform[String](SoundSet(_).key, identity),
    ),
  )

  val clockSoundSet = Form(
    single(
      "set" -> text
        .verifying(ClockSoundSet contains _)
        .transform[String](ClockSoundSet(_).key, identity),
    ),
  )

  val bg = Form(
    single(
      "bg" -> text.verifying(Background contains _),
    ),
  )

  val bgImg = Form(
    single(
      "bgImg" -> urlText,
    ),
  )

  val thickGrid = Form(
    single(
      "thickGrid" -> text.verifying(Set("0", "1") contains _),
    ),
  )

  val zen = Form(
    single(
      "zen" -> text.verifying(Set("0", "1") contains _),
    ),
  )

  val notation = Form(
    single(
      "notation" -> text.verifying(Notations.allToString contains _),
    ),
  )

  val customTheme = Form(
    mapping(
      "boardColor" -> text(maxLength = 30),
      "boardImg"   -> urlText,
      "gridColor"  -> text(maxLength = 30),
      "gridWidth"  -> number.verifying(Set(0, 1, 2, 3) contains _),
      "handsColor" -> text(maxLength = 30),
      "handsImg"   -> urlText,
    )(CustomTheme.apply)(CustomTheme.unapply),
  )

  val customBackground = Form(
    mapping(
      "light"     -> boolean,
      "bgPage"    -> text(maxLength = 30),
      "bgImg"     -> urlText,
      "font"      -> text(maxLength = 30),
      "accent"    -> text(maxLength = 30),
      "primary"   -> text(maxLength = 30),
      "secondary" -> text(maxLength = 30),
      "brag"      -> text(maxLength = 30),
      "green"     -> text(maxLength = 30),
      "red"       -> text(maxLength = 30),
    )(CustomBackground.apply)(CustomBackground.unapply),
  )

}
