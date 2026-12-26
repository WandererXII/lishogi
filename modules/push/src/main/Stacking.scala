package lila.push

// key is sent as the web push notification tag, grouping notifications of the same kind
// androidChannel is the id of a notification channel created by the app
sealed abstract private class Stacking(val key: String, val androidChannel: String)

private object Stacking {

  case object GameFinish        extends Stacking("gameFinish", "corresGameUpdate")
  case object GameMove          extends Stacking("gameMove", "corresGameUpdate")
  case object GameTakebackOffer extends Stacking("gameTakebackOffer", "corresGameUpdate")
  case object GameDrawOffer     extends Stacking("gameDrawOffer", "corresGameUpdate")
  case object NewMessage        extends Stacking("newMessage", "newMessage")
  case object ChallengeCreate   extends Stacking("challengeCreate", "corresChallengeCreate")
  case object ChallengeAccept   extends Stacking("challengeAccept", "corresChallengeAccept")
}
