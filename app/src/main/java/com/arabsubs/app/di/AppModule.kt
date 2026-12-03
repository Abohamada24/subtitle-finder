package com.arabsubs.app.di

import android.content.Context
import androidx.room.Room
import com.arabsubs.app.data.*
import com.arabsubs.core.source.*
import com.arabsubs.core.util.Http
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton fun http(): Http = Http()
    @Provides @Singleton fun keyStore(@ApplicationContext c: Context) = KeyStore(c)
    @Provides @Singleton fun keyProvider(k: KeyStore): KeyProvider = k
    @Provides @Singleton fun sources(h: Http, k: KeyProvider): List<SubtitleSource> = SourceRegistry.all(h, k)
    @Provides @Singleton fun aggregator(s: List<@JvmSuppressWildcards SubtitleSource>, h: Http) = SubtitleAggregator(s, Cinemeta(h))
    @Provides @Singleton fun updates(h: Http) = UpdateChecker(h)
    @Provides @Singleton fun imdb(h: Http) = com.arabsubs.core.source.ImdbSuggest(h)
    @Provides @Singleton fun db(@ApplicationContext c: Context) = Room.databaseBuilder(c, AppDb::class.java, "arabsubs.db").addMigrations(object : androidx.room.migration.Migration(1, 2) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) { db.execSQL("ALTER TABLE favorites ADD COLUMN language TEXT NOT NULL DEFAULT 'ar'") }
    }).build()
    @Provides fun dao(db: AppDb) = db.dao()
    @Provides @Singleton fun saver(@ApplicationContext c: Context, k: KeyStore) = SubtitleSaver(c, k)
}
