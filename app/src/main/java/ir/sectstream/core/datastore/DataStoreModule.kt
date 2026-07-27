package ir.sectstream.core.datastore

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ir.sectstream.core.common.AppDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
public object DataStoreModule {

    private const val DATASTORE_FILE = "settings.preferences_pb"
    private const val TAG = "SectStreamSettings"

    @Provides
    @Singleton
    public fun providePreferencesDataStore(
        @ApplicationContext context: Context,
        dispatchers: AppDispatchers,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        /**
         * A corrupt preferences file must not brick the app on launch. Recovering with defaults
         * is the correct trade: settings are reconstructible, an unusable app is not.
         */
        corruptionHandler = ReplaceFileCorruptionHandler { exception ->
            Log.w(TAG, "settings store corrupt, recovering with defaults: ${exception.javaClass.simpleName}")
            emptyPreferences()
        },
        scope = CoroutineScope(dispatchers.io + SupervisorJob()),
        produceFile = { File(context.filesDir, "datastore/$DATASTORE_FILE") },
    )
}
