// A headless "ScreepT on a PC", from the same engine: the other end of the tests on a phone or emulator.
plugins { application }
dependencies { implementation(project(":engine")) }
application { mainClass.set("peer.Peer") }
tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8"; options.release.set(17) }
