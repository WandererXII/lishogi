package lila.analyse

import scala.util.chaining._
import scala.util.matching.Regex

import play.api.i18n.Lang

import shogi.format.Glyph

import lila.i18n.Translator
import lila.i18n.{ I18nKeys => trans }
import lila.tree.Eval._

sealed trait Advice {
  def judgment: Advice.Judgement
  def info: Info
  def prev: Info

  def ply   = info.ply
  def turn  = info.turn
  def color = info.color
  def cp    = info.cp
  def mate  = info.mate

  // client-side template, e.g. `i18n{blunder;}i18n{dotSymbol;} i18n{bestMoveWasX;[usi:12.7g7f]}`
  def makeComment: String =
    (this match {
      case Advice.MateAdvice(seq, _, _, _) => i18n(seq.descKey)
      case Advice.CpAdvice(judgment, _, _) => i18n(judgment.key)
    }) + s"${i18n(trans.dotSymbol.key)} " + {
      info.variation.headOption ?? { usi =>
        i18n(trans.bestMoveWasX.key, lila.common.String.usiNotationFormat(ply - 1, usi))
      }
    }

  // `i18n{key;arg1;arg2}`, args split on `;` by `renderComment` and the client `replaceI18nPatterns`
  private def i18n(key: String, args: String*): String =
    s"i18n{$key;${args.mkString(";")}}"

}

object Advice {

  private val templateKeys: Set[String] =
    Set(
      trans.dotSymbol.key,
      trans.bestMoveWasX.key,
      MateSequence.MateCreated.descKey,
      MateSequence.MateDelayed.descKey,
      MateSequence.MateLost.descKey,
    ) ++ Judgement.all.map(_.key)

  private val i18nTemplateRegex = """i18n\{([^}]*)\}""".r
  private val usiTemplateRegex  = """\[usi:\d+\.([^\]]+)\]""".r

  // Renders a `makeComment` template as plain text for API and file exports,
  // with the best move in USI
  def renderComment(template: String)(implicit lang: Lang): String = {
    val translated = i18nTemplateRegex.replaceAllIn(
      template,
      m => {
        val parts = m.group(1).split(';').map(_.trim).filter(_.nonEmpty).toList
        val text = parts match {
          case key :: args if templateKeys(key) => Translator.txt.literal(key, args, lang)
          case _                                => m.matched
        }
        Regex.quoteReplacement(text)
      },
    )
    usiTemplateRegex.replaceAllIn(translated, m => Regex.quoteReplacement(m.group(1)))
  }

  sealed abstract class Judgement(val glyph: Glyph, val key: String) {
    override def toString = key
  }
  object Judgement {
    object Inaccuracy extends Judgement(Glyph.MoveOrDropAssessment.dubious, trans.inaccuracy.key)
    object Mistake    extends Judgement(Glyph.MoveOrDropAssessment.mistake, trans.mistake.key)
    object Blunder    extends Judgement(Glyph.MoveOrDropAssessment.blunder, trans.blunder.key)

    val all = List(Inaccuracy, Mistake, Blunder)
  }

  // no judgement based on a missing eval
  def apply(prev: Info, info: Info): Option[Advice] =
    (!prev.isEmpty && !info.isEmpty) ?? (CpAdvice(prev, info) orElse MateAdvice(prev, info))

  private[analyse] case class CpAdvice(
      judgment: Advice.Judgement,
      info: Info,
      prev: Info,
  ) extends Advice

  private[analyse] object CpAdvice {

    private def cpWinningChances(cp: Double): Double = 2 / (1 + Math.exp(-0.0007 * cp)) - 1

    private val winningChanceJudgments = List(
      .3 -> Judgement.Blunder,
      .2 -> Judgement.Mistake,
      .1 -> Judgement.Inaccuracy,
    )

    def apply(prev: Info, info: Info): Option[CpAdvice] =
      for {
        cp     <- prev.cp map (_.ceiled.centipawns)
        infoCp <- info.cp map (_.ceiled.centipawns)
        prevWinningChances    = cpWinningChances(cp)
        currentWinningChances = cpWinningChances(infoCp)
        delta = (currentWinningChances - prevWinningChances) pipe { d =>
          info.color.fold(-d, d)
        }
        judgment <- winningChanceJudgments find { case (d, _) => d <= delta } map (_._2)
      } yield CpAdvice(judgment, info, prev)
  }

  sealed trait MateSequence {
    def descKey: String
  }
  object MateSequence {
    case object MateCreated extends MateSequence {
      val descKey = trans.mateCreatedDescription.key
    }
    case object MateDelayed extends MateSequence {
      val descKey = trans.mateDelayedDescription.key
    }
    case object MateLost extends MateSequence {
      val descKey = trans.mateLostDescription.key
    }

    def apply(prev: Option[Mate], next: Option[Mate]): Option[MateSequence] =
      (prev, next).some collect {
        case (None, Some(n)) if n.negative                  => MateSequence.MateCreated
        case (Some(p), None) if p.positive                  => MateSequence.MateLost
        case (Some(p), Some(n)) if p.positive && n.negative => MateSequence.MateLost
      }
  }

  private[analyse] case class MateAdvice(
      sequence: MateSequence,
      judgment: Judgement,
      info: Info,
      prev: Info,
  ) extends Advice
  private[analyse] object MateAdvice {

    def apply(prev: Info, info: Info): Option[MateAdvice] = {
      def invertCp(cp: Cp)       = cp invertIf info.color.gote
      def invertMate(mate: Mate) = mate invertIf info.color.gote
      def prevCp                 = prev.cp.map(invertCp).??(_.centipawns)
      def nextCp                 = info.cp.map(invertCp).??(_.centipawns)
      MateSequence(prev.mate map invertMate, info.mate map invertMate) flatMap { sequence =>
        import Judgement._
        import MateSequence._
        val judgment: Option[Judgement] = sequence match {
          case MateCreated if prevCp < -4000 => Option(Inaccuracy)
          case MateCreated if prevCp < -1000 => Option(Mistake)
          case MateCreated                   => Option(Blunder)
          case MateLost if nextCp > 4000     => Option(Inaccuracy)
          case MateLost if nextCp > 1000     => Option(Mistake)
          case MateLost                      => Option(Blunder)
          case MateDelayed                   => None
        }
        judgment map { MateAdvice(sequence, _, info, prev) }
      }
    }
  }

}
