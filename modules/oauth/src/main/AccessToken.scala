package lila.oauth

import com.roundeights.hasher.Algo
import org.joda.time.DateTime
import reactivemongo.api.bson._

import lila.common.Bearer
import lila.user.User

case class AccessToken(
    id: AccessToken.Id,
    userId: User.ID,
    createdAt: Option[DateTime],
    description: Option[String], // for personal access tokens
    usedAt: Option[DateTime] = None,
    scopes: List[OAuthScope],
    clientOrigin: Option[String],
    expires: Option[DateTime],
)

object AccessToken {

  case class Id(value: String) extends AnyVal
  object Id {
    def from(bearer: Bearer) = Id(Algo.sha256(bearer.secret).hex)
  }

  // a freshly created token with its secret, which is never stored
  case class WithPlain(token: AccessToken, plain: Bearer)

  case class ForAuth(
      userId: User.ID,
      scopes: List[OAuthScope],
      clientOrigin: Option[String],
      expires: Option[DateTime],
  ) {
    def isExpired = expires.exists(_.isBeforeNow)
  }

  object BSONFields {
    val id           = "_id"
    val userId       = "userId"
    val createdAt    = "created"
    val description  = "description"
    val usedAt       = "used"
    val scopes       = "scopes"
    val clientOrigin = "clientOrigin"
    val expires      = "expires"
  }

  import OAuthScope.scopeHandler

  import lila.db.BSON
  import lila.db.dsl._

  private[oauth] val forAuthProjection = $doc(
    BSONFields.userId       -> true,
    BSONFields.scopes       -> true,
    BSONFields.clientOrigin -> true,
    BSONFields.expires      -> true,
  )

  implicit private[oauth] val idHandler: BSONHandler[Id] =
    stringAnyValHandler[Id](_.value, Id.apply)

  implicit val ForAuthBSONReader: BSONDocumentReader[ForAuth] = new BSONDocumentReader[ForAuth] {
    def readDocument(doc: BSONDocument) =
      for {
        userId <- doc.getAsTry[User.ID](BSONFields.userId)
        scopes <- doc.getAsTry[List[OAuthScope]](BSONFields.scopes)
        origin  = doc.getAsOpt[String](BSONFields.clientOrigin)
        expires = doc.getAsOpt[DateTime](BSONFields.expires)
      } yield ForAuth(userId, scopes, origin, expires)
  }

  implicit val AccessTokenBSONHandler: BSON[AccessToken] = new BSON[AccessToken] {

    import BSONFields._

    def reads(r: BSON.Reader): AccessToken =
      AccessToken(
        id = r.get[Id](id),
        userId = r str userId,
        createdAt = r.getO[DateTime](createdAt),
        description = r strO description,
        usedAt = r.getO[DateTime](usedAt),
        scopes = r.get[List[OAuthScope]](scopes),
        clientOrigin = r strO clientOrigin,
        expires = r.getO[DateTime](expires),
      )

    def writes(w: BSON.Writer, o: AccessToken) =
      $doc(
        id           -> o.id,
        userId       -> o.userId,
        createdAt    -> o.createdAt,
        description  -> o.description,
        usedAt       -> o.usedAt,
        scopes       -> o.scopes,
        clientOrigin -> o.clientOrigin,
        expires      -> o.expires,
      )
  }
}
