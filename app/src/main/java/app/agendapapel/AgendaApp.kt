package app.agendapapel

import android.app.Application
import app.agendapapel.data.AgendaDb
import app.agendapapel.data.Prefs
import app.agendapapel.data.Repository
import app.agendapapel.notify.Alarms
import app.agendapapel.notify.Notifications
import app.agendapapel.recog.Recognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AgendaApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var db: AgendaDb
        private set
    lateinit var prefs: Prefs
        private set
    val recognizer = Recognizer()
    lateinit var repo: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        db = AgendaDb.build(this)
        prefs = Prefs(this)
        repo = Repository(this, db.dao(), recognizer, prefs, appScope)
        Notifications.createChannels(this)
        appScope.launch {
            recognizer.ensureModel()
        }
        appScope.launch {
            Alarms.rescheduleAll(this@AgendaApp)
        }
    }

    companion object {
        lateinit var instance: AgendaApp
            private set
    }
}
