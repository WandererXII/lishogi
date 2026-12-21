package lila.learn

import org.specs2.mutable.Specification

class LearnInputTest extends Specification {

  import StageProgress.Score

  def bindScore(stage: String, level: String, score: String) =
    LearnForm.scoreForm.bind(Map("stage" -> stage, "level" -> level, "score" -> score))

  "StageProgress.withScore" should {
    "ignore out of range levels" in {
      StageProgress.empty.withScore(0, Score(1)) must_== StageProgress.empty
      StageProgress.empty.withScore(-5, Score(1)) must_== StageProgress.empty
      StageProgress.empty.withScore(2000000000, Score(1)) must_== StageProgress.empty
    }
    "pad and set valid levels" in {
      StageProgress.empty.withScore(3, Score(2)).scores must_== Vector(Score(0), Score(0), Score(2))
      StageProgress.empty.withScore(32, Score(3)).scores.size must_== 32
    }
  }

  "LearnProgress.withScore" should {
    "cap the number of stages" in {
      val full = (1 to 60).foldLeft(LearnProgress.empty(LearnProgress.Id("u"))) { (p, i) =>
        p.withScore(ScoreEntry(s"s$i", 1, 1))
      }
      full.stages.size must_== LearnProgress.maxStages
      full.withScore(ScoreEntry("s1", 2, 3)).stages("s1").scores must_== Vector(Score(1), Score(3))
    }
    "always accept current stages" in {
      val full = (1 to 60).foldLeft(LearnProgress.empty(LearnProgress.Id("u"))) { (p, i) =>
        p.withScore(ScoreEntry(s"s$i", 1, 1))
      }
      val withAll = LearnProgress.stageKeys.foldLeft(full) { (p, k) =>
        p.withScore(ScoreEntry(k, 1, 2))
      }
      (LearnProgress.stageKeys.forall(withAll.stages.contains) must beTrue) and
        (withAll.stages.size must_== LearnProgress.maxStages + LearnProgress.stageKeys.size) and
        (withAll.withScore(ScoreEntry("s99", 1, 1)).stages.contains("s99") must beFalse)
    }
  }

  "score form" should {
    "accept what the client sends" in {
      bindScore("checkmate1", "16", "3").value must beSome(ScoreEntry("checkmate1", 16, 3))
      bindScore("outOfCheck", "1", "0").hasErrors must beFalse
    }
    "reject bad input" in {
      bindScore("king", "0", "1").hasErrors must beTrue
      bindScore("king", "-5", "1").hasErrors must beTrue
      bindScore("king", "2000000000", "1").hasErrors must beTrue
      bindScore("king", "1", "99").hasErrors must beTrue
      bindScore("king", "1", "-1").hasErrors must beTrue
      bindScore("$x", "1", "1").hasErrors must beTrue
      bindScore("a.b", "1", "1").hasErrors must beTrue
      bindScore("a" * 31, "1", "1").hasErrors must beTrue
    }
  }

  "scores form" should {
    def entries(n: Int) =
      (0 until n).flatMap { i =>
        List(s"scores[$i].stage" -> "king", s"scores[$i].level" -> "1", s"scores[$i].score" -> "3")
      }.toMap
    "accept up to 200 entries" in {
      LearnForm.scoresForm.bind(entries(200)).hasErrors must beFalse
    }
    "reject more than 200 entries" in {
      LearnForm.scoresForm.bind(entries(201)).hasErrors must beTrue
    }
    "reject a bad entry" in {
      LearnForm.scoresForm.bind(entries(1) + ("scores[0].level" -> "0")).hasErrors must beTrue
    }
  }
}
