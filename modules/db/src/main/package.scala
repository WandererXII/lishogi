package lila

import reactivemongo.api.commands.CommandException
import reactivemongo.api.commands.WriteResult

package object db extends PackageObject {

  def recoverDuplicateKey[A](f: WriteResult => A): PartialFunction[Throwable, A] = {
    case wr: WriteResult if isDuplicateKey(wr) => f(wr)
  }
  def ignoreDuplicateKey: PartialFunction[Throwable, Unit] = {
    case wr: WriteResult if isDuplicateKey(wr) => ()
    case CommandException.Code(11000)          => () // findAndModify upsert
  }

  def isDuplicateKey(wr: WriteResult) =
    wr.code.contains(11000) || wr.writeErrors.exists(_.code == 11000)

  private[db] def logger = lila.log("db")
}
