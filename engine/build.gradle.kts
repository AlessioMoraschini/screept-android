// The chat engine of ScreepT (SCPT-Link: Noise + X25519 + ML-KEM-768, groups, relay and server client).
// Its code lives ONLY in ScreepT_Repository, a git submodule pinned to a release: here it is just compiled.
// To take a newer engine: git -C screept fetch --depth 1 origin tag vX.Y.Z && git -C screept checkout vX.Y.Z
plugins { `java-library` }

sourceSets.main {
    java.setSrcDirs(listOf(rootDir.resolve("screept/ScreepT_Crypter/src/main/java")))
    java.include("screept/crypter/link/**", "screept/crypter/group/**", "screept/crypter/engine/**")
    // Desktop only: files and pictures of the Crypter, and the relay process
    java.exclude(
        "**/engine/FileCrypter.java", "**/engine/StegoPicture.java", "**/engine/SetReceiver.java",
        "**/engine/TextCrypter.java", "**/engine/SecurityRating.java", "**/engine/FolderBranch.java",
        "**/relay/GroupRelayLauncher.java", "**/relay/GroupRelayMain.java",
    )
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(8)
    options.compilerArgs.add("-Xlint:-options")
}
