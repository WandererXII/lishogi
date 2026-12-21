package lila.learn

import org.joda.time.DateTime

case class LearnProgress(
    _id: LearnProgress.Id,
    stages: Map[String, StageProgress],
    createdAt: DateTime,
    updatedAt: DateTime,
) {

  def id = _id

  // Current stages always fit. Other new keys are refused once the map holds maxStages keys,
  // so the map never grows past maxStages + stageKeys.size.
  def accepts(score: ScoreEntry) =
    stages.contains(score.stage) ||
      LearnProgress.stageKeys(score.stage) ||
      stages.sizeIs < LearnProgress.maxStages

  def withScore(score: ScoreEntry) =
    if (!accepts(score)) this
    else
      copy(
        stages = stages + (
          score.stage -> stages
            .getOrElse(score.stage, StageProgress.empty)
            .withScore(score.level, StageProgress.Score(score.score))
        ),
        updatedAt = DateTime.now,
      )
}

object LearnProgress {

  case class Id(value: String) extends AnyVal

  val maxStages = 50

  // Stage keys of the current lessons, keep in sync with ui/learn/src/stages/*.ts
  // (checked by ui/learn/test/stage-keys.test.ts)
  val stageKeys: Set[String] = Set(
    "introduction",
    "king",
    "gold",
    "silver",
    "knight",
    "lance",
    "bishop",
    "rook",
    "pawn",
    "capture",
    "drop",
    "protection",
    "check1",
    "outOfCheck",
    "checkmate1",
    "setup",
    "repetition",
    "value",
  )

  def empty(id: Id) =
    LearnProgress(
      _id = id,
      stages = Map.empty,
      createdAt = DateTime.now,
      updatedAt = DateTime.now,
    )
}
