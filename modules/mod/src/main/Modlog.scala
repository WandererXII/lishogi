package lila.mod

import org.joda.time.DateTime

import lila.report.Mod
import lila.report.Suspect

case class Modlog(
    mod: String,
    user: Option[String],
    action: String,
    details: Option[String] = None,
    date: DateTime = DateTime.now,
) {

  def showAction =
    action match {
      case Modlog.alt                 => "mark as alt"
      case Modlog.unalt               => "un-mark as alt"
      case Modlog.engine              => "mark as engine"
      case Modlog.unengine            => "un-mark as engine"
      case Modlog.booster             => "mark as booster"
      case Modlog.unbooster           => "un-mark as booster"
      case Modlog.deletePost          => "delete forum post"
      case Modlog.disableTwoFactor    => "disable 2fa"
      case Modlog.closeAccount        => "close account"
      case Modlog.selfCloseAccount    => "self close account"
      case Modlog.reopenAccount       => "reopen account"
      case Modlog.openTopic           => "reopen topic"
      case Modlog.closeTopic          => "close topic"
      case Modlog.showTopic           => "show topic"
      case Modlog.hideTopic           => "unfeature topic"
      case Modlog.stickyTopic         => "sticky topic"
      case Modlog.unstickyTopic       => "un-sticky topic"
      case Modlog.setTitle            => "set JSA title"
      case Modlog.removeTitle         => "remove JSA title"
      case Modlog.setEmail            => "set email address"
      case Modlog.deleteTeam          => "delete team"
      case Modlog.disableTeam         => "disable team"
      case Modlog.enableTeam          => "enable team"
      case Modlog.terminateTournament => "terminate tournament"
      case Modlog.chatTimeout         => "chat timeout"
      case Modlog.troll               => "shadowban"
      case Modlog.untroll             => "un-shadowban"
      case Modlog.permissions         => "set permissions"
      case Modlog.lifetimePatron      => "grant lifetime patron"
      case Modlog.kickFromRankings    => "kick from rankings"
      case Modlog.reportban           => "reportban"
      case Modlog.unreportban         => "un-reportban"
      case Modlog.rankban             => "rankban"
      case Modlog.unrankban           => "un-rankban"
      case Modlog.modMessage          => "send message"
      case Modlog.cheatDetected       => "game lost by cheat detection"
      case Modlog.cli                 => "run CLI command"
      case Modlog.garbageCollect      => "garbage collect"
      case Modlog.streamerDecline     => "decline streamer"
      case Modlog.streamerList        => "list streamer"
      case Modlog.streamerUnlist      => "unlist streamer"
      case Modlog.streamerTier        => "set streamer tier"
      case Modlog.puzzleDelete        => "delete puzzle"
      case Modlog.puzzleCloseReport   => "close puzzle report"
      case Modlog.puzzleReopenReport  => "reopen puzzle report"
      case Modlog.teamKick            => "kick from team"
      case Modlog.teamEdit            => "edited team"
      case Modlog.setKidMode          => "set kid mode"
      case Modlog.deletePmsAndChats   => "clear PMs and chats"
      case Modlog.viewPrivateComms    => "view private messages"
      case a                          => a
    }

  override def toString = s"$mod $showAction ${~user}"
}

object Modlog {

  def make(mod: Mod, sus: Suspect, action: String, details: Option[String] = None): Modlog =
    Modlog(
      mod = mod.user.id,
      user = sus.user.id.some,
      action = action,
      details = details,
    )

  val alt                 = "alt"
  val unalt               = "unalt"
  val engine              = "engine"
  val unengine            = "unengine"
  val booster             = "booster"
  val unbooster           = "unbooster"
  val troll               = "troll"
  val untroll             = "untroll"
  val permissions         = "permissions"
  val lifetimePatron      = "lifetimePatron"
  val disableTwoFactor    = "disableTwoFactor"
  val closeAccount        = "closeAccount"
  val selfCloseAccount    = "selfCloseAccount"
  val reopenAccount       = "reopenAccount"
  val deletePost          = "deletePost"
  val openTopic           = "openTopic"
  val closeTopic          = "closeTopic"
  val showTopic           = "showTopic"
  val hideTopic           = "hideTopic"
  val stickyTopic         = "stickyTopic"
  val unstickyTopic       = "unstickyTopic"
  val setTitle            = "setTitle"
  val removeTitle         = "removeTitle"
  val setEmail            = "setEmail"
  val deleteTeam          = "deleteTeam"
  val disableTeam         = "disableTeam"
  val enableTeam          = "enableTeam"
  val terminateTournament = "terminateTournament "
  val chatTimeout         = "chatTimeout "
  val kickFromRankings    = "kickFromRankings"
  val reportban           = "reportban"
  val unreportban         = "unreportban"
  val rankban             = "rankban"
  val unrankban           = "unrankban"
  val modMessage          = "modMessage"
  val cheatDetected       = "cheatDetected"
  val cli                 = "cli"
  val garbageCollect      = "garbageCollect"
  val streamerDecline     = "streamerDecline"
  val streamerList        = "streamerList"
  val streamerUnlist      = "streamerunlist"
  val streamerTier        = "streamerTier"
  val puzzleDelete        = "puzzleDelete"
  val puzzleCloseReport   = "puzzleCloseReport"
  val puzzleReopenReport  = "puzzleReopenReport"
  val teamKick            = "teamKick"
  val teamEdit            = "teamEdit"
  val setKidMode          = "setKidMode"
  val deletePmsAndChats   = "deletePmsAndChats"
  val viewPrivateComms    = "viewPrivateComms"
  val alert               = "alert"
}
