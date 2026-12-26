package lila.api

import scala.concurrent.Await
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._

import org.specs2.mutable.Specification

import lila.common.LightUser
import lila.common.config.BaseUrl
import lila.common.config.MaxPerSecond
import lila.game.NotationDump.WithFlags

class ExportFilenameTest extends Specification {

  val api = new GameApiV2(
    notationDump =
      new NotationDump(new lila.game.NotationDump(BaseUrl("http://localhost"), null), null, null),
    gameRepo = null,
    tournamentRepo = null,
    pairingRepo = null,
    arrangementRepo = null,
    playerRepo = null,
    analysisRepo = null,
    bookmarkApi = null,
    getLightUser = new LightUser.Getter(_ => fuccess(None)),
    realPlayerApi = null,
  )(global, null)

  val game = ApiTestGames.make()

  def name(c: GameApiV2.Config, g: lila.game.Game = game) =
    Await.result(api.filename(g, c), 5.seconds)
  def one(f: GameApiV2.Format, csa: Boolean = false) =
    GameApiV2.OneConfig(
      f,
      imported = false,
      WithFlags(csa = csa),
      noDelay = false,
      playerFile = None,
    )
  def tour(f: GameApiV2.Format) =
    GameApiV2.ByTournamentConfig("tourid", f, WithFlags(), MaxPerSecond(20))

  "export filename" should {
    "kif" in { name(one(GameApiV2.Format.NOTATION)) must endWith(".kif") }
    "csa" in { name(one(GameApiV2.Format.NOTATION, csa = true)) must endWith(".csa") }
    "csa asked for a minishogi game gives kif" in {
      val mini = game.copy(position = shogi.Position(None, shogi.variant.Minishogi))
      name(one(GameApiV2.Format.NOTATION, csa = true), mini) must endWith(".kif")
    }
    "single game json" in { name(one(GameApiV2.Format.JSON)) must endWith(s"_${game.id}.json") }
    "tournament ndjson" in { name(tour(GameApiV2.Format.JSON)) must endWith(s"_${game.id}.ndjson") }
  }
}
