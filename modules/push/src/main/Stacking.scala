package lila.push

// key is sent as the web push notification tag, grouping notifications of the same kind
sealed abstract private class Stacking(val key: String)

private object Stacking {

  case object GameFinish        extends Stacking("gameFinish")
  case object GameMove          extends Stacking("gameMove")
  case object GameTakebackOffer extends Stacking("gameTakebackOffer")
  case object GameDrawOffer     extends Stacking("gameDrawOffer")
  case object NewMessage        extends Stacking("newMessage")
  case object ChallengeCreate   extends Stacking("challengeCreate")
  case object ChallengeAccept   extends Stacking("challengeAccept")
}
