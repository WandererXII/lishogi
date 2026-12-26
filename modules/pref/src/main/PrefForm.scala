package lila.pref

import play.api.data.Forms._
import play.api.data._

import lila.common.Form.urlText

object PrefForm {

  private def checkedNumber(choices: Seq[(Int)]) =
    number.verifying(choices contains _)

  private lazy val booleanNumber =
    number.verifying(Pref.BooleanPref.verify)

  private def boolToInt(b: Boolean) = if (b) 1 else 0

  // A save only has the changed preference, missing ones keep their current value
  val pref = Form(
    mapping(
      "display" -> mapping(
        "animation"          -> optional(checkedNumber(Pref.Animation.choices)),
        "coords"             -> optional(checkedNumber(Pref.Coords.choices)),
        "colorName"          -> optional(checkedNumber(Pref.ColorName.choices)),
        "clearHands"         -> optional(booleanNumber),
        "handsBackground"    -> optional(booleanNumber),
        "highlightLastDests" -> optional(booleanNumber),
        "highlightCheck"     -> optional(booleanNumber),
        "squareOverlay"      -> optional(booleanNumber),
        "destination"        -> optional(booleanNumber),
        "dropDestination"    -> optional(booleanNumber),
        "replay"             -> optional(checkedNumber(Pref.Replay.choices)),
        "boardLayout"        -> optional(checkedNumber(Pref.BoardLayout.choices)),
        "zen"                -> optional(booleanNumber),
        "noFlags"            -> optional(booleanNumber),
        "noRanks"            -> optional(booleanNumber),
        "resizeHandle"       -> optional(checkedNumber(Pref.ResizeHandle.choices)),
      )(DisplayData.apply)(DisplayData.unapply),
      "behavior" -> mapping(
        "moveEvent"     -> optional(checkedNumber(Pref.MoveEvent.choices)),
        "premove"       -> optional(booleanNumber),
        "takeback"      -> optional(checkedNumber(Pref.Takeback.choices)),
        "submitMove"    -> optional(checkedNumber(Pref.SubmitMove.choices)),
        "confirmResign" -> optional(checkedNumber(Pref.ConfirmResign.choices)),
        "keyboardMove"  -> optional(booleanNumber),
      )(BehaviorData.apply)(BehaviorData.unapply),
      "clock" -> mapping(
        "audible"  -> optional(checkedNumber(Pref.ClockAudible.choices)),
        "tenths"   -> optional(checkedNumber(Pref.ClockTenths.choices)),
        "sound"    -> optional(booleanNumber),
        "moretime" -> optional(checkedNumber(Pref.Moretime.choices)),
      )(ClockData.apply)(ClockData.unapply),
      "follow"        -> optional(booleanNumber),
      "challenge"     -> optional(checkedNumber(Pref.Challenge.choices)),
      "tourChallenge" -> optional(checkedNumber(Pref.Challenge.tourChoices)),
      "message"       -> optional(checkedNumber(Pref.Message.choices)),
      "studyInvite"   -> optional(checkedNumber(Pref.StudyInvite.choices)),
      "insightsShare" -> optional(booleanNumber),
    )(PrefData.apply)(PrefData.unapply),
  )

  private val pathOfKey = Map(
    "zen"           -> "display.zen",
    "premove"       -> "behavior.premove",
    "takeback"      -> "behavior.takeback",
    "submitMove"    -> "behavior.submitMove",
    "confirmResign" -> "behavior.confirmResign",
    "moretime"      -> "clock.moretime",
    "clockTenths"   -> "clock.tenths",
    "clockSound"    -> "clock.sound",
    "follow"        -> "follow",
    "challenge"     -> "challenge",
    "message"       -> "message",
  )

  // key as in the json of the preferences, none if the key or the value is invalid
  def changeOf(key: String, value: String): Option[Pref => Pref] =
    if (key == "notation")
      notation.bind(Map(key -> value)).value map { v => (p: Pref) => p.set(key, v) | p }
    else
      pathOfKey.get(key).filter(_ => value.nonEmpty) flatMap { path =>
        pref.bind(Map(path -> value)).value map { data => data.apply(_: Pref) }
      }

  case class DisplayData(
      animation: Option[Int],
      coords: Option[Int],
      colorName: Option[Int],
      clearHands: Option[Int],
      handsBackground: Option[Int],
      highlightLastDests: Option[Int],
      highlightCheck: Option[Int],
      squareOverlay: Option[Int],
      destination: Option[Int],
      dropDestination: Option[Int],
      replay: Option[Int],
      boardLayout: Option[Int],
      zen: Option[Int],
      noFlags: Option[Int],
      noRanks: Option[Int],
      resizeHandle: Option[Int],
  )

  case class BehaviorData(
      moveEvent: Option[Int],
      premove: Option[Int],
      takeback: Option[Int],
      submitMove: Option[Int],
      confirmResign: Option[Int],
      keyboardMove: Option[Int],
  )

  case class ClockData(
      audible: Option[Int],
      tenths: Option[Int],
      sound: Option[Int],
      moretime: Option[Int],
  )

  case class PrefData(
      display: DisplayData,
      behavior: BehaviorData,
      clock: ClockData,
      follow: Option[Int],
      challenge: Option[Int],
      tourChallenge: Option[Int],
      message: Option[Int],
      studyInvite: Option[Int],
      insightsShare: Option[Int],
  ) {

    def apply(pref: Pref) =
      pref.copy(
        takeback = behavior.takeback | pref.takeback,
        moretime = clock.moretime | pref.moretime,
        clockAudible = clock.audible | pref.clockAudible,
        clockTenths = clock.tenths | pref.clockTenths,
        clockSound = clock.sound.fold(pref.clockSound)(_ == 1),
        follow = follow.fold(pref.follow)(_ == 1),
        highlightLastDests = display.highlightLastDests.fold(pref.highlightLastDests)(_ == 1),
        highlightCheck = display.highlightCheck.fold(pref.highlightCheck)(_ == 1),
        squareOverlay = display.squareOverlay.fold(pref.squareOverlay)(_ == 1),
        destination = display.destination.fold(pref.destination)(_ == 1),
        dropDestination = display.dropDestination.fold(pref.dropDestination)(_ == 1),
        replay = display.replay | pref.replay,
        colorName = display.colorName | pref.colorName,
        challenge = challenge | pref.challenge,
        tourChallenge = tourChallenge | pref.tourChallenge,
        message = message | pref.message,
        studyInvite = studyInvite | pref.studyInvite,
        premove = behavior.premove.fold(pref.premove)(_ == 1),
        boardLayout = display.boardLayout | pref.boardLayout,
        animation = display.animation | pref.animation,
        coords = display.coords | pref.coords,
        clearHands = display.clearHands.fold(pref.clearHands)(_ == 1),
        handsBackground = display.handsBackground.fold(pref.handsBackground)(_ == 1),
        submitMove = behavior.submitMove | pref.submitMove,
        insightsShare = insightsShare.fold(pref.insightsShare)(_ == 1),
        confirmResign = behavior.confirmResign | pref.confirmResign,
        keyboardMove = behavior.keyboardMove | pref.keyboardMove,
        zen = display.zen | pref.zen,
        noFlags = display.noFlags | pref.noFlags,
        noRanks = display.noRanks | pref.noRanks,
        resizeHandle = display.resizeHandle | pref.resizeHandle,
        moveEvent = behavior.moveEvent | pref.moveEvent,
      )
  }

  object PrefData {
    def apply(pref: Pref): PrefData =
      PrefData(
        display = DisplayData(
          highlightLastDests = boolToInt(pref.highlightLastDests).some,
          highlightCheck = boolToInt(pref.highlightCheck).some,
          squareOverlay = boolToInt(pref.squareOverlay).some,
          destination = boolToInt(pref.destination).some,
          dropDestination = boolToInt(pref.dropDestination).some,
          boardLayout = pref.boardLayout.some,
          animation = pref.animation.some,
          coords = pref.coords.some,
          clearHands = boolToInt(pref.clearHands).some,
          handsBackground = boolToInt(pref.handsBackground).some,
          replay = pref.replay.some,
          colorName = pref.colorName.some,
          zen = pref.zen.some,
          noFlags = pref.noFlags.some,
          noRanks = pref.noRanks.some,
          resizeHandle = pref.resizeHandle.some,
        ),
        behavior = BehaviorData(
          moveEvent = pref.moveEvent.some,
          premove = boolToInt(pref.premove).some,
          takeback = pref.takeback.some,
          submitMove = pref.submitMove.some,
          confirmResign = pref.confirmResign.some,
          keyboardMove = pref.keyboardMove.some,
        ),
        clock = ClockData(
          audible = pref.clockAudible.some,
          tenths = pref.clockTenths.some,
          sound = boolToInt(pref.clockSound).some,
          moretime = pref.moretime.some,
        ),
        follow = boolToInt(pref.follow).some,
        challenge = pref.challenge.some,
        tourChallenge = pref.tourChallenge.some,
        message = pref.message.some,
        studyInvite = pref.studyInvite.some,
        insightsShare = boolToInt(pref.insightsShare).some,
      )
  }

  def prefOf(p: Pref): Form[PrefData] = pref fill PrefData(p)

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
