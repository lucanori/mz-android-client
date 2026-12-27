package it.mz.client

import android.content.Context
import it.mz.client.core.ReleaseCheckState
import it.mz.client.core.ReleaseCheckStore

/** Only anonymous public release metadata and the last attempted check time. */
internal class UpdatePreference(context:Context):ReleaseCheckStore {
    private val prefs=context.applicationContext.getSharedPreferences("mz_release_check",Context.MODE_PRIVATE)
    override fun read()=ReleaseCheckState(prefs.getLong("last_attempt",-1).takeIf{it>=0},prefs.getString("verified_tag",null))
    override fun beginAttempt(now:Long):ReleaseCheckState?=synchronized(lock){
        val previous=read()
        if(!previous.due(now)||!prefs.edit().putLong("last_attempt",now).commit())null else previous
    }
    override fun finishAttempt(now:Long,verifiedTag:String):Boolean=synchronized(lock){
        read().lastAttempt==now&&prefs.edit().putString("verified_tag",verifiedTag).commit()
    }
    private companion object { val lock=Any() }
}
