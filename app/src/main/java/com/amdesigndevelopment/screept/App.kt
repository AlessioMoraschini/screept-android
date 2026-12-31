package com.amdesigndevelopment.screept

import android.app.Application
import java.io.File

class App : Application() {
    lateinit var chat: Chat
        private set
    val updater by lazy { Updater(this) }
    lateinit var background: Background
        private set
    @Volatile var visible = false

    override fun onCreate() {
        super.onCreate()
        File(cacheDir, Files.SHARED).deleteRecursively() // copies in clear made to open or share a file
        File(cacheDir, "backup.tmp").delete() // a backup interrupted by the end of the app
        Diary.open(File(filesDir, "background.txt"))
        Diary.note("app started")
        chat = Chat(this, Vault(this), Prefs(this))
        background = Background(this)
    }
}
