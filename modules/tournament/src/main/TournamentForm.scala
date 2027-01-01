package lila.tournament

import java.time.Instant
import scala.util.chaining._

import play.api.data.Forms._
import play.api.data._
import play.api.data.validation
import play.api.data.validation.Constraint
import play.api.data.validation.Constraints

import shogi.Mode
import shogi.format.forsyth.Sfen

import lila.common.Form._
import lila.common.LilaTime
import lila.hub.LightTeam._
import lila.user.User

final class TournamentForm {

  import TournamentForm._

  def create(user: User, teamBattleId: Option[TeamID] = none) =
    form(user, none) fill TournamentSetup(
      name = teamBattleId.isEmpty option user.titleUsername,
      format = (if (teamBattleId.isDefined) Format.Arena.key else Format.Robin.key).some,
      timeControlSetup = TimeControl.DataForm.Setup.default,
      minutes = minutesDefault.some,
      startDate = none,
      finishDate = none,
      variant = shogi.variant.Standard.id.toString.some,
      position = none,
      rated = true.some,
      password = none,
      candidatesOnly = false.some,
      maxPlayers = none,
      conditions = Condition.DataForm.AllSetup.default,
      teamBattleByTeam = teamBattleId,
      berserkable = true.some,
      streakable = true.some,
      proMode = false.some,
      description = none,
      icon = none,
      hasChat = true.some,
    )

  def edit(user: User, tour: Tournament) =
    form(user, tour.some) fill TournamentSetup(
      name = tour.name.some,
      format = tour.format.key.some,
      timeControlSetup = TimeControl.DataForm.Setup(tour.timeControl),
      minutes = tour.isArena option tour.minutes,
      startDate = tour.startsAt.some,
      finishDate = tour.hasArrangements option tour.finishesAt,
      variant = tour.variant.id.toString.some,
      position = tour.position,
      rated = tour.mode.rated.some,
      password = tour.password,
      candidatesOnly = tour.candidatesOnly.some,
      maxPlayers = tour.maxPlayers,
      conditions = Condition.DataForm.AllSetup(tour.conditions),
      teamBattleByTeam = none,
      berserkable = tour.berserkable.some,
      streakable = tour.streakable.some,
      proMode = tour.proMode.some,
      description = tour.description,
      icon = tour.icon,
      hasChat = tour.hasChat.some,
    )

  private val nameType = cleanText.verifying(
    Constraints minLength 2,
    Constraints maxLength 30,
    Constraints.pattern(
      regex = """[\p{L}\p{N}-\s:,;_]+""".r,
      error = "invalidCharacters",
    ),
    Constraint[String] { (t: String) =>
      if (t.toLowerCase contains "lishogi")
        validation.Invalid(validation.ValidationError("mustNotContainLishogi"))
      else validation.Valid
    },
  )

  private val notTooFar = Constraint[Instant] { (date: Instant) =>
    val max = LilaTime.plusYears(nowInstant, 1)
    if (date isAfter max)
      validation.Invalid(validation.ValidationError("error.max", LilaTime formatDay max))
    else validation.Valid
  }

  private def form(user: User, prev: Option[Tournament]) =
    Form {
      makeMapping(user, prev) pipe { m =>
        prev.fold(
          m.verifying("tourFinishInFuture", _.validFutureFinish),
        ) { tour =>
          m
            .verifying(
              "tourFinishInFuture",
              tour.isFinished || _.validFutureFinish,
            )
            .verifying(
              "tourVariantLocked",
              _.realVariant == tour.variant || tour.nbPlayers == 0,
            )
            .verifying(
              "tourClockLocked",
              _.timeControlSetup.convert.key == tour.timeControl.key || tour.nbPlayers == 0,
            )
            .verifying(
              "tourRatedLocked",
              _.realMode == tour.mode || tour.nbPlayers == 0,
            )
            .verifying(
              "tourProModeLocked",
              ~_.proMode == tour.proMode || tour.nbPlayers == 0,
            )
            .verifying(
              "tourFormatLocked",
              _.realFormat == tour.format,
            )
            .verifying(
              "tourCandidatesLocked",
              ~_.candidatesOnly == tour.candidatesOnly || !tour.candidatesOnly || tour.candidates.isEmpty,
            )
            .verifying(
              "tourDurationLocked",
              !tour.isFinished || _.realMinutes == tour.minutes,
            )
        }
      }
    }

  private def makeMapping(user: User, prev: Option[Tournament]) =
    mapping(
      "name"             -> optional(nameType),
      "format"           -> optional(stringIn(Format.all.map(_.key).toSet)),
      "timeControlSetup" -> TimeControl.DataForm.setup,
      "minutes"          -> optional(number),
      "startDate" -> optional(
        ISODateTimeOrTimestamp.isoDateTimeOrTimestamp.verifying(notTooFar),
      ),
      "finishDate"       -> optional(ISODateTimeOrTimestamp.isoDateTimeOrTimestamp),
      "variant"          -> optional(text.verifying(v => guessVariant(v).isDefined)),
      "position"         -> optional(lila.common.Form.sfen.clean),
      "rated"            -> optional(boolean),
      "password"         -> optional(nonEmptyText),
      "candidatesOnly"   -> optional(boolean),
      "maxPlayers"       -> optional(number),
      "conditions"       -> Condition.DataForm.all,
      "teamBattleByTeam" -> optional(nonEmptyText),
      "berserkable"      -> optional(boolean),
      "streakable"       -> optional(boolean),
      "proMode"          -> optional(boolean),
      "description"      -> optional(cleanNonEmptyText(maxLength = 3000)),
      "icon"             -> optional(cleanNonEmptyText(maxLength = 32)),
      "hasChat"          -> optional(boolean),
    )(TournamentSetup.apply)(TournamentSetup.unapply)
      .transform[TournamentSetup](
        // keep the start once started (the input is disabled), or when cleared on edit;
        // the start position can't change once started either
        s =>
          prev.fold(s) { tour =>
            if (tour.isCreated && s.startDate.isDefined) s
            else if (tour.isCreated) s.copy(startDate = tour.startsAt.some)
            else s.copy(startDate = tour.startsAt.some, position = tour.position)
          },
        identity,
      )
      .transform[TournamentSetup](
        s => s.copy(position = s.position.map(lila.common.Form.sfen.canonical(_, s.realVariant))),
        identity,
      )
      .verifying("tourInvalidPosition", _.validPosition)
      .verifying(
        "tourInvalidDuration",
        _.validMinutes(lila.security.Granter(_.ManageTournament)(user)),
      )
      .verifying("tourEndTooEarly", _.validFinishDate)
      .verifying("tourCannotBeRated", _.validRatedVariant)
      .verifying("tourNoArenaCorrespondence", _.validTimeControl)
      .verifying("tourDurationTooShort", _.validSufficientDuration)
      .verifying("tourDurationTooLong", _.validNotExcessiveDuration)
      .verifying("tourTeamBattleArenaOnly", _.validTeamBattleFormat)
      .verifying("tourTeamBattleNoCandidates", _.validCandidates)
      .verifying(Constraint[TournamentSetup] { (s: TournamentSetup) =>
        if (s.validMaxPlayers) validation.Valid
        else
          validation.Invalid(
            validation.ValidationError("tourInvalidMaxPlayers", Format.maxPlayers(s.realFormat)),
          )
      })
}

object TournamentForm {

  import play.api.libs.json._

  // `shown` keeps the user ids the form was filled with
  val coOrganizers = Form(
    tuple(
      "coOrganizers" -> text(maxLength = 5000),
      "shown"        -> text(maxLength = 5000),
    ),
  )

  // json from the tag input, or plain comma separated names without js
  def parseUserIds(input: String): List[User.ID] =
    scala.util
      .Try(Json.parse(input))
      .toOption
      .flatMap(_.asOpt[List[JsObject]])
      .fold(input.split(',').toList)(_.flatMap(o => (o \ "value").asOpt[String]))
      .map(name => User.normalize(name.trim))
      .filter(_.nonEmpty)
      .distinct

  import shogi.variant._

  val minutes =
    (20 to 60 by 5) ++ (70 to 120 by 10) ++ (150 to 360 by 30) ++ (420 to 600 by 60) :+ 720
  val minutesDefault = 60

  // rounds up: the date picker drops the milliseconds, and the seconds once opened
  def minutesBetween(start: Instant, finish: Instant): Int =
    math.ceil((finish.toEpochMilli - start.toEpochMilli) / 60000d).toInt

  val validVariants =
    List(Standard, Minishogi, Chushogi, Annanshogi, Kyotoshogi, Checkshogi, Dobutsu)

  def guessVariant(from: String): Option[Variant] =
    validVariants.find { v =>
      v.key == from || from.toIntOption.exists(v.id ==)
    }
}

private[tournament] case class TournamentSetup(
    name: Option[String],
    format: Option[String],
    timeControlSetup: TimeControl.DataForm.Setup,
    minutes: Option[Int],
    startDate: Option[Instant],
    finishDate: Option[Instant],
    variant: Option[String],
    position: Option[Sfen],
    rated: Option[Boolean],
    password: Option[String],
    candidatesOnly: Option[Boolean],
    maxPlayers: Option[Int],
    conditions: Condition.DataForm.AllSetup,
    teamBattleByTeam: Option[String],
    berserkable: Option[Boolean],
    streakable: Option[Boolean],
    proMode: Option[Boolean],
    description: Option[String],
    icon: Option[String],
    hasChat: Option[Boolean],
) {

  def realMode =
    if (position.filterNot(_.initialOf(realVariant)).isDefined) Mode.Casual
    else Mode(rated | true)

  def realVariant = variant.flatMap(TournamentForm.guessVariant) | shogi.variant.Standard

  def realFormat = format.flatMap(Format.byKey) | Format.Arena

  def realStartDate = startDate.getOrElse(nowInstant)

  def realMinutes = finishDate
    .ifTrue(realFormat != Format.Arena)
    .map(TournamentForm.minutesBetween(realStartDate, _))
    .orElse(minutes)
    .getOrElse(TournamentForm.minutesDefault)

  def validPosition = position.fold(true) { sfen =>
    sfen.toPosition(realVariant).exists(_.playable(strict = true))
  }

  def validMinutes(granted: Boolean) =
    realFormat != Format.Arena || (~minutes.map(m => granted || TournamentForm.minutes.contains(m)))

  def validFutureFinish =
    if (realFormat == Format.Arena) realStartDate.plusMinutes(realMinutes).isAfterNow
    else finishDate.fold(true)(_.isAfterNow)

  def validFinishDate =
    realFormat == Format.Arena || finishDate.exists(_ isAfter realStartDate.plusMinutes(19))

  def validTimeControl = timeControlSetup.isRealTime || realFormat != Format.Arena

  def validRatedVariant =
    realMode == Mode.Casual ||
      lila.game.Game.allowRated(position, timeControlSetup.clock, realVariant)

  def validSufficientDuration =
    if (timeControlSetup.isRealTime)
      estimateNumberOfGamesOneCanPlay >= (if (realFormat == Format.Arena) 3 else 1)
    else realMinutes > 180

  def validNotExcessiveDuration =
    realMinutes <= minutesMax

  def validTeamBattleFormat = realFormat == Format.Arena || teamBattleByTeam.isEmpty

  def validCandidates = !(~candidatesOnly) || teamBattleByTeam.isEmpty

  def validMaxPlayers =
    maxPlayers.isEmpty || maxPlayers.exists(mp => mp <= Format.maxPlayers(realFormat) && mp > 1)

  def isPrivate = password.isDefined || conditions.teamMember.isDefined

  private def minutesMax =
    if (realFormat == Format.Arena) TournamentForm.minutes.last else 24 * 60 * 365 / 3

  private def estimateNumberOfGamesOneCanPlay: Double =
    (realMinutes * 60) / estimatedGameSeconds

  // There are 2 players, and they don't always use all their time (0.8)
  // add 15 seconds for pairing delay
  private def estimatedGameSeconds: Double = {
    (60 * timeControlSetup.clockTime + 30 * timeControlSetup.clockIncrement + timeControlSetup.clockByoyomi * 20 * timeControlSetup.periods) * 2 * 0.8
  } + 15

}
