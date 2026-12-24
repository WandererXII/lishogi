package lila.shoginet

import scala.concurrent.Await
import scala.concurrent.duration._

import akka.actor.ActorSystem
import org.joda.time.DateTime
import org.specs2.mutable.Specification
import org.specs2.specification.AfterAll

import shogi.format.forsyth.Sfen
import shogi.variant.Standard

class MoveDbTest extends Specification with AfterAll {

  sequential

  implicit private val system: ActorSystem = ActorSystem("moveDbTest")
  override def afterAll(): Unit            = { Await.ready(system.terminate(), 10.seconds); () }

  private def client(key: String) =
    Client.anon.copy(_id = Client.Key(key), skill = Client.Skill.Move)
  private val a = client("a")
  private val b = client("b")

  private def move(gameId: String, usis: String*) = Work.Move(
    _id = Work.makeId,
    ply = usis.size,
    game = Work.Game(gameId, None, None, Standard, usis mkString " "),
    currentSfen = shogi.Replay
      .positionsWhileValid(~shogi.format.usi.Usi.readList(usis.toList), None, Standard)
      ._1
      .toList
      .last
      .toSfen,
    level = 1,
    engine = "fairy",
    clock = None,
    tries = 0,
    lastTryByKey = None,
    acquired = None,
    delayMillis = None,
    createdAt = DateTime.now,
  )

  private def acquire(db: MoveDB, c: Client) = Await.result(db acquire c, 5.seconds)
  private def post(db: MoveDB, id: Work.Id, c: Client, move: String) =
    db.postResult(
      id,
      c,
      JsonApi.Request.PostMove(
        JsonApi.Request.Shoginet(Client.Version("1"), c.key),
        JsonApi.Request.MoveResult(move),
      ),
    )

  "takeback and a different move" should {
    "get its own work" in {
      val db = new MoveDB
      db add move("g1", "7g7f")
      acquire(db, a).map(_.game.moves) must beSome("7g7f")
      db add move("g1", "2g2f")
      acquire(db, a).map(_.game.moves) must beSome("2g2f")
    }
    "not duplicate a request for the same position" in {
      val db = new MoveDB
      db add move("g1", "7g7f")
      db add move("g1", "7g7f")
      acquire(db, a) must beSome
      acquire(db, b) must beNone
    }
  }

  "failed move" should {
    "alternate between clients and then be given up" in {
      val db = new MoveDB
      db add move("g2", "7g7f")
      val work = acquire(db, a).get
      post(db, work.id, a, "nonsense")
      acquire(db, a) must beNone
      acquire(db, b).map(_.id) must beSome(work.id)
      post(db, work.id, b, "nonsense")
      acquire(db, b) must beNone
      acquire(db, a).map(_.id) must beSome(work.id)
      post(db, work.id, a, "nonsense")
      acquire(db, b) must beNone
    }
  }

  "job position" should {
    "always be a single line with an sfen" in {
      val sfen = "4k4/9/9/9/9/9/9/9/4K4 b R2b 5"
      def position(s: String) =
        JsonApi.fromGame(Work.Game("g4", Sfen(s).some, None, Standard, "")).position.value
      position(sfen) must_== sfen
      position("4k4/9/9/9/9/9/9/9/4K4 b -") must_== "4k4/9/9/9/9/9/9/9/4K4 b -"
      position(s"$sfen\nquit") must_== sfen
      position(s"$sfen moves 7g7f") must_== sfen
    }
  }
}
