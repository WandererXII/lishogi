package lila.round

import lila.common.IpAddress
import lila.game.Game
import lila.user.User
import lila.user.UserRepo

final class SelfReport(
    tellRound: TellRound,
    userRepo: UserRepo,
    proxyRepo: GameProxyRepo,
)(implicit ec: scala.concurrent.ExecutionContext) {

  private val whitelist = Set("treehugger")

  def apply(
      userId: Option[User.ID],
      ip: IpAddress,
      fullId: Game.FullId,
      name: String,
  ): Funit =
    !userId.exists(whitelist.contains) ?? {
      userId.??(userRepo.named) flatMap { user =>
        val known = user.exists(_.marks.engine)
        lila.mon.cheat.cssBot.increment()
        // user.ifTrue(!known && name != "ceval") ?? { u =>
        //   Env.report.api.autoBotReport(u.id, referer, name)
        // }
        def doLog(): Unit =
          if (name != "ceval") {
            lila
              .log("cheat")
              .branch("jslog")
              .info(
                s"$ip https://lishogi.org/$fullId ${user.fold("anon")(_.id)} $name",
              )
          }
        if (fullId.value == "________") fuccess(doLog())
        else
          proxyRepo.pov(fullId.value) flatMap {
            _ ?? { pov =>
              if (!known) doLog()
              // only the player can report themselves; for anon players the full id is enough
              val notThePlayer = pov.player.userId.exists(uid => !userId.contains(uid))
              if (notThePlayer)
                lila
                  .log("cheat")
                  .branch("jslog")
                  .warn(s"Self report $name on ${pov.gameId} ${pov.color} by ${userId | "anon"}")
              if (!notThePlayer && Set("ceval", "rcb", "ccs")(name)) fuccess {
                tellRound(
                  pov.gameId,
                  lila.round.actorApi.round.Cheat(pov.color),
                )
              }
              else funit
            }
          }
      }
    }
}
