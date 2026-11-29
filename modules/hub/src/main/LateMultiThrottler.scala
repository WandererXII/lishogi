package lila.hub

import scala.concurrent.ExecutionContext
import scala.concurrent.duration._

import akka.actor._

/** Delays the work, only runs once at a time per id. Work is ran as late as possible.
  */
final class LateMultiThrottler(
    executionTimeout: Option[FiniteDuration] = None,
    logger: lila.log.Logger,
)(implicit ec: ExecutionContext)
    extends Actor {

  import LateMultiThrottler._

  var executions = Set.empty[String] // scheduled or running
  var running    = Set.empty[String] // run started: work arriving now may not be seen by it
  var rerun      = Map.empty[String, Work]

  def receive: Receive = {

    case work: Work if running.contains(work.id) => rerun = rerun + (work.id -> work)

    case Work(id, run, delayOption, timeoutOption) if !executions.contains(id) =>
      implicit val system = context.system
      lila.common.Future.delay(delayOption | 0.seconds) {
        self ! Started(id)
        timeoutOption.orElse(executionTimeout).fold(run()) { timeout =>
          run().withTimeout(
            duration = timeout,
            error = lila.base.LilaException(s"LateMultiThrottler timed out after $timeout"),
          )
        } addEffectAnyway {
          self ! Done(id)
        }
      }
      executions = executions + id

    case _: Work     => // already scheduled, the pending run will read fresh state
    case Started(id) => running = running + id
    case Done(id) =>
      executions = executions - id
      running = running - id
      rerun.get(id) foreach { work =>
        rerun = rerun - id
        self ! work
      }

    case x => logger.branch("LateMultiThrottler").warn(s"Unsupported message $x")
  }
}

object LateMultiThrottler {

  def apply(
      executionTimeout: Option[FiniteDuration] = None,
      logger: lila.log.Logger,
  )(implicit ec: ExecutionContext, system: ActorSystem) =
    system.actorOf(Props(new LateMultiThrottler(executionTimeout, logger)))

  case class Work(
      id: String,
      run: () => Funit,
      delay: Option[FiniteDuration],  // how long to wait before running
      timeout: Option[FiniteDuration], // how long to wait before timing out
  )

  case class Started(id: String)
  case class Done(id: String)

  def work(
      id: String,
      run: => Funit,
      delay: Option[FiniteDuration] = None,
      timeout: Option[FiniteDuration] = None,
  ) =
    Work(id, () => run, delay, timeout)
}
