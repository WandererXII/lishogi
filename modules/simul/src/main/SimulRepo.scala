package lila.simul

import reactivemongo.api.bson._

import shogi.Status
import shogi.variant.Variant

import lila.common.paginator.Paginator
import lila.db.BSON
import lila.db.dsl._
import lila.db.paginator.Adapter
import lila.user.User

final private[simul] class SimulRepo(simulColl: Coll)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  implicit private val SimulStatusBSONHandler: BSONHandler[SimulStatus] = tryHandler[SimulStatus](
    { case BSONInteger(v) => SimulStatus(v) toTry s"No such simul status: $v" },
    x => BSONInteger(x.id),
  )
  implicit private val ShogiStatusBSONHandler: BSONHandler[Status] =
    lila.game.BSONHandlers.StatusBSONHandler
  implicit private val VariantBSONHandler: BSONHandler[Variant] = quickHandler[Variant](
    { case BSONInteger(v) => Variant.orDefault(v) },
    x => BSONInteger(x.id),
  )
  import lila.game.clock.Clock.Config
  implicit private val clockHandler: BSONDocumentHandler[Config] = Macros.handler[Config]
  implicit private val ClockBSONHandler: BSONDocumentHandler[SimulClock] =
    Macros.handler[SimulClock]
  implicit private val PlayerBSONHandler: BSONDocumentHandler[SimulPlayer] =
    Macros.handler[SimulPlayer]
  implicit private val ApplicantBSONHandler: BSONDocumentHandler[SimulApplicant] =
    Macros.handler[SimulApplicant]
  implicit private val SimulPairingBSONHandler: BSON[SimulPairing] = new BSON[SimulPairing] {
    def reads(r: BSON.Reader) =
      SimulPairing(
        player = r.get[SimulPlayer]("player"),
        gameId = r str "gameId",
        status = r.get[Status]("status"),
        wins = r boolO "wins",
        hostColor = r.strO("hostColor").flatMap(shogi.Color.fromName) | shogi.Sente,
      )
    def writes(w: BSON.Writer, o: SimulPairing) =
      $doc(
        "player"    -> o.player,
        "gameId"    -> o.gameId,
        "status"    -> o.status,
        "wins"      -> o.wins,
        "hostColor" -> o.hostColor.name,
      )
  }

  implicit private val SimulBSONHandler: BSONDocumentHandler[Simul] = Macros.handler[Simul]

  private val createdSelect  = $doc("status" -> SimulStatus.Created.id)
  private val startedSelect  = $doc("status" -> SimulStatus.Started.id)
  private val finishedSelect = $doc("status" -> SimulStatus.Finished.id)
  private val createdSort    = $sort desc "createdAt"

  def find(id: Simul.ID): Fu[Option[Simul]] =
    simulColl.byId[Simul](id)

  def byIds(ids: List[Simul.ID]): Fu[List[Simul]] =
    simulColl.byIds[Simul](ids)

  def findStarted(id: Simul.ID): Fu[Option[Simul]] =
    find(id) map (_ filter (_.isStarted))

  def findCreated(id: Simul.ID): Fu[Option[Simul]] =
    find(id) map (_ filter (_.isCreated))

  def findPending(hostId: String): Fu[List[Simul]] =
    simulColl.list[Simul](createdSelect ++ $doc("hostId" -> hostId))

  private val featurableSelect = $doc("featurable" -> true)

  def allCreatedFeaturable: Fu[List[Simul]] =
    simulColl
      .find(
        // hits partial index hostSeenAt_-1
        createdSelect ++ featurableSelect ++ $doc(
          "hostSeenAt" $gte nowInstant.minusSeconds(12),
        ),
      )
      .sort(createdSort)
      .cursor[Simul]()
      .list(10) map {
      _.foldLeft(List.empty[Simul]) {
        case (acc, sim)
            if !acc.exists(_.hostId == sim.hostId) && (sim.popular || sim.createdAt.isAfter(
              nowInstant.minusHours(4),
            )) =>
          sim :: acc
        case (acc, _) => acc
      }.sortBy(-_.nbAccepted)
    }

  def hostId(id: Simul.ID): Fu[Option[User.ID]] =
    simulColl.primitiveOne[User.ID]($id(id), "hostId")

  def allStarted: Fu[List[Simul]] =
    simulColl
      .find(startedSelect)
      .sort(createdSort)
      .cursor[Simul]()
      .list()

  def allFinishedFeaturable(max: Int): Fu[List[Simul]] =
    simulColl
      .find(finishedSelect ++ featurableSelect)
      .sort($sort desc "finishedAt")
      .cursor[Simul]()
      .list(max)

  def finishedFeaturablePager(page: Int): Fu[Paginator[Simul]] =
    Paginator(
      adapter = new Adapter[Simul](
        collection = simulColl,
        selector = finishedSelect ++ featurableSelect,
        projection = none,
        sort = $sort desc "finishedAt",
      ),
      currentPage = page,
      maxPerPage = lila.common.config.MaxPerPage(20),
    )

  def allNotFinished =
    simulColl.list[Simul]($doc("status" $ne SimulStatus.Finished.id))

  def create(simul: Simul, featurable: Boolean): Funit =
    simulColl.insert one {
      SimulBSONHandler.writeTry(simul).get ++ featurable.??(featurableSelect)
    } void

  def update(simul: Simul) =
    simulColl.update
      .one(
        $id(simul.id),
        $set(SimulBSONHandler writeTry simul get) ++ $unset(
          List(
            "position"         -> simul.position,
            "estimatedStartAt" -> simul.estimatedStartAt,
            "team"             -> simul.team,
          ).collect { case (field, None) => field },
        ),
      )
      .void

  def remove(simul: Simul) =
    simulColl.delete.one($id(simul.id)).void

  def setHostGameId(simul: Simul, gameId: String) =
    simulColl.update
      .one(
        $id(simul.id),
        $set("hostGameId" -> gameId),
      )
      .void

  def setHostSeenNow(simul: Simul) =
    simulColl.update
      .one(
        $id(simul.id),
        $set("hostSeenAt" -> nowInstant),
      )
      .void
}
