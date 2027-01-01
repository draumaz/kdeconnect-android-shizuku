package org.kde.kdeconnect

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import org.kde.kdeconnect_tp.BuildConfig

internal object MockContext {
    fun create(mockSharedPrefs: MockSharedPreference = MockSharedPreference(), block: Context.() -> Unit = {}) : Context {
        return mockk<Context> {
            every { getSharedPreferences(any(), Context.MODE_PRIVATE) } returns mockSharedPrefs
            every { packageName } returns BuildConfig.APPLICATION_ID
            every { applicationContext } returns this
            block()
        }
    }
}
