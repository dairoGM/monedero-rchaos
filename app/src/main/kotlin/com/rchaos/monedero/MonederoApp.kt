package com.rchaos.monedero

import android.app.Application
import android.content.Context
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.hilt.work.HiltWorkerFactory
import androidx.room.Room
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.work.Configuration
import com.rchaos.monedero.data.Api
import com.rchaos.monedero.data.AuthRepository
import com.rchaos.monedero.data.Config
import com.rchaos.monedero.data.Presence
import com.rchaos.monedero.data.SessionStore
import com.rchaos.monedero.data.SyncEngine
import com.rchaos.monedero.data.SyncManager
import com.rchaos.monedero.data.WalletDb
import com.rchaos.monedero.data.WalletRepository
import com.rchaos.monedero.ui.AppRoot
import com.rchaos.monedero.ui.CardExporter
import com.rchaos.monedero.ui.CardSounds
import com.rchaos.monedero.ui.MonederoTheme
import com.rchaos.monedero.ui.PoolCardSounds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@HiltAndroidApp
class MonederoApp : Application(), Configuration.Provider {
    @Inject lateinit var workers: HiltWorkerFactory
    @Inject lateinit var sync: SyncManager
    @Inject lateinit var presence: Presence
    override val workManagerConfiguration get() = Configuration.Builder().setWorkerFactory(workers).build()
    override fun onCreate() { super.onCreate(); sync.start(); presence.start() }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC // Las teclas de volumen ajustan los avisos del lector.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent { MonederoTheme { AppRoot() } }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton fun api() = Api(Config.SUPABASE_URL, Config.SUPABASE_KEY)
    @Provides @Singleton fun db(@ApplicationContext c: Context): WalletDb = Room.databaseBuilder(c, WalletDb::class.java, "monedero.db").build()
    @Provides @Singleton fun session(@ApplicationContext c: Context) = SessionStore(
        EncryptedSharedPreferences.create(
            c, "sesion", MasterKey.Builder(c).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    )
    @Provides @Singleton fun engine(api: Api, db: WalletDb, s: SessionStore) = SyncEngine(api, db, s)
    @Provides @Singleton fun manager(@ApplicationContext c: Context, e: SyncEngine, s: SessionStore) = SyncManager(c, e, s)
    @Provides @Singleton fun wallet(db: WalletDb, s: SessionStore) = WalletRepository(db, s)
    @Provides @Singleton fun auth(api: Api, s: SessionStore) = AuthRepository(api, s)
    @Provides @Singleton fun presence(api: Api, s: SessionStore) = Presence(api, s)
    @Provides @Singleton fun exporter(@ApplicationContext c: Context) = CardExporter(c)
    @Provides @Singleton fun sounds(@ApplicationContext c: Context): CardSounds = PoolCardSounds(c)
}
