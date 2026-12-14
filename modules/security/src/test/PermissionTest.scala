package lila.security

import org.specs2.mutable.Specification

class PermissionTest extends Specification {

  private def can(p: Permission)(role: Permission) = Granter(p, Seq(role.dbKey))

  "Cli permission" should {
    "use an upper-case db key so the CLI grant command can set it" in {
      Permission.Cli.dbKey must_== "ROLE_CLI"
      Permission.allByDbKey.get("ROLE_CLI") must beSome(Permission.Cli: Permission)
    }
  }

  "removed UserEvaluate role" should {
    "be ignored" in {
      Permission("ROLE_USER_EVALUATE") must beNone
      Permission(Seq("ROLE_USER_EVALUATE", "ROLE_HUNTER")) must_== Set(Permission.Hunter)
      Granter.byRoles(_.SeeReport)(Seq("ROLE_USER_EVALUATE")) must beFalse
    }
  }

  "Shusher" should {
    "get mod notes but not dox" in {
      Granter.byRoles(_.ModNote)(Seq("ROLE_SHUSHER")) must beTrue
      Granter.byRoles(_.Doxing)(Seq("ROLE_SHUSHER")) must beFalse
    }
  }

  "ViewIpPrint" should {
    "be held by everyone who had access through Doxing" in {
      List[Permission](Permission.Doxing, Permission.Admin, Permission.SuperAdmin)
        .forall(can(Permission.ViewIpPrint)) must beTrue
    }
    "not give the rest of Doxing" in {
      can(Permission.Doxing)(Permission.ViewIpPrint) must beFalse
    }
    "not come with the other mod packages" in {
      List[Permission](Permission.Hunter, Permission.Shusher, Permission.IpBan)
        .exists(can(Permission.ViewIpPrint)) must beFalse
    }
  }
}
