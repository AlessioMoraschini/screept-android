// The chat engine of ScreepT (SCPT-Link: Noise + X25519 + ML-KEM-768, groups, relay and server client).
// Its code lives in ScreepT_Repository, a git submodule pinned to a release: here it is just compiled.
// For now src/ holds the "link" package (and SecureLink, Identity) of the coming ScreepT 0.9.132, used instead of the one of the submodule:
// when that is released move the submodule to its tag, delete src/ and the two lines that name it.
// The same for the group/ files there: they are those of the coming ScreepT 0.9.134 (messages deleted in the groups, backups).
// To take a newer engine: git -C screept fetch --depth 1 origin tag vX.Y.Z && git -C screept checkout vX.Y.Z
plugins { `java-library` }

val released = rootDir.resolve("screept/ScreepT_Crypter/src/main/java")

sourceSets.main {
    java.setSrcDirs(listOf(released, file("src/main/java")))
    java.exclude { it.file.startsWith(released.resolve("screept/crypter/link")) || it.file.name in listOf("GroupEvent.java", "GroupState.java", "GroupNode.java") && it.file.parentFile == released.resolve("screept/crypter/group") || it.file.name in listOf("SecureLink.java", "Identity.java") && it.file.parentFile == released.resolve("screept/crypter/engine") }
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
