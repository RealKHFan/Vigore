package io.github.realkhfan.vigore

import android.content.Context
import io.github.realkhfan.vigore.data.Store

/**
 * One store per process, shared by the activity, the step counter and the reminders, so nothing opens a second
 * database or backup writer. Open it off the main thread.
 */
object Stores {
    @Volatile var store: Store? = null
        private set

    fun get(context: Context): Store = store ?: synchronized(this) { store ?: Store.open(context.applicationContext).also { store = it } }
}
