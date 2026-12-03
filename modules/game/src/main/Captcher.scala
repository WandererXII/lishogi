package lila.game

import akka.actor._
import akka.pattern.pipe
import cats.data.NonEmptyList

import shogi.Position
import shogi.Replay

import lila.common.Captcha
import lila.hub.actorApi.captcha._

final private class Captcher(gameRepo: GameRepo)(implicit ec: scala.concurrent.ExecutionContext)
    extends Actor {

  def receive = {

    case AnyCaptcha => sender() ! Impl.current

    case GetCaptcha(id: String) => Impl.get(id).pipeTo(sender()).unit

    case actorApi.NewCaptcha => Impl.refresh.unit

    case ValidCaptcha(id: String, solution: String) =>
      Impl.get(id).map(_.exists(_ valid solution)).pipeTo(sender()).unit

    case Captcher.Add(c) => Impl.add(c)
  }

  private object Impl {

    def get(id: String): Fu[Option[Captcha]] =
      find(id) match {
        case None    => getFromDb(id) map { c => c foreach addLater; c }
        case Some(c) => fuccess(c.some)
      }

    def current = challenges.head

    def refresh =
      createFromDb map { _ foreach addLater }

    // futures run off the actor: let the actor itself update `challenges`
    private def addLater(c: Captcha): Unit = self ! Captcher.Add(c)

    // Private stuff

    private val capacity   = 256
    private var challenges = NonEmptyList.one(Captcha.default)

    def add(c: Captcha): Unit = {
      find(c.gameId) ifNone {
        challenges =
          NonEmptyList(c, challenges.toList.filterNot(_ == Captcha.default) take capacity)
      }
    }

    private def find(id: String): Option[Captcha] =
      challenges.find(_.gameId == id)

    private def createFromDb: Fu[Option[Captcha]] =
      findCheckmateInDb(100) flatMap {
        _.fold(findCheckmateInDb(1))(g => fuccess(g.some))
      } map { _ ?? makeCaptcha }

    private def findCheckmateInDb(distribution: Int): Fu[Option[Game]] =
      gameRepo findRandomMinishogiCheckmate distribution

    private def getFromDb(id: String): Fu[Option[Captcha]] =
      gameRepo game id map { _ ?? makeCaptcha }

    private def makeCaptcha(game: Game): Option[Captcha] =
      for {
        _         <- game.variant.minishogi option true // sanity check
        rewinded  <- rewind(game.usis)
        solutions <- solve(rewinded)
      } yield Captcha(game.id, sfen(rewinded), rewinded.color.sente, solutions)

    // Not looking for drop checkmates or checking promotions
    private def solve(position: Position): Option[Captcha.Solutions] =
      position.moveActors.values
        .flatMap { case moveActor =>
          moveActor.toUsis filter { usi =>
            position(usi).toOption.fold(false)(_.status.contains(shogi.Status.Mate))
          }
        }
        .to(List) map { usi =>
        s"${usi.orig}${usi.dest}" // we don't care about promotions
      } toNel

    private def rewind(moves: Usis): Option[Position] =
      Replay
        .fromUsi(
          moves.dropRight(1),
          none,
          shogi.variant.Minishogi,
        )
        .valid
        .toOption

    private def sfen(position: Position): String =
      position.toSfenWithoutMoveNumber.value
  }
}

private object Captcher {
  private case class Add(c: Captcha)
}
