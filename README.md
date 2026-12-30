# grim-minestom

This library requires the SlopeMP/embeddedskriptminestom parent project. It has no standalone launcher or Gradle wrapper. Run `./gradlew :grim-minestom:test` from the parent checkout.

The `common/` tree contains Grim's checks and prediction engine with the embedded Skript controls. The `minestom/` tree contains the Minestom platform and PacketEvents adapter. They compile together as one Gradle subproject. The upstream branch is [Aechronis/Grim minestom](https://github.com/Aechronis/Grim/tree/minestom). The common sources also incorporate changes from [GrimAnticheat/Grim](https://github.com/GrimAnticheat/Grim/commit/ebcbebf).
