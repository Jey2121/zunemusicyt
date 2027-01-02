package com.example.di

import android.content.Context
import androidx.room.Room
import com.example.data.local.database.DownloadedTrackDao
import com.example.data.local.database.FollowedArtistDao
import com.example.data.local.database.HistoryDao
import com.example.data.local.database.LyricsCacheDao
import com.example.data.local.database.PlaylistDao
import com.example.data.local.database.PodcastDao
import com.example.data.local.database.VideoIdMappingDao
import com.example.data.local.database.ZuneDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideZuneDatabase(@ApplicationContext context: Context): ZuneDatabase {
        return Room.databaseBuilder(
            context,
            ZuneDatabase::class.java,
            "zune_music_hybrid.db"
        )
            // Migraciones explícitas obligatorias para preservar playlists guardadas (`accountKey = "shared"`),
            // artistas seguidos, favoritos, historial y descargas locales sin destrucción de tablas.
            .addMigrations(
                ZuneDatabase.MIGRATION_3_4,
                ZuneDatabase.MIGRATION_4_5,
                ZuneDatabase.MIGRATION_5_6,
                ZuneDatabase.MIGRATION_6_7,
                ZuneDatabase.MIGRATION_7_8
            )
            .build()
    }

    @Provides
    fun providePlaylistDao(database: ZuneDatabase): PlaylistDao = database.playlistDao()

    @Provides
    fun provideDownloadedTrackDao(database: ZuneDatabase): DownloadedTrackDao =
        database.downloadedTrackDao()

    @Provides
    fun provideHistoryDao(database: ZuneDatabase): HistoryDao = database.historyDao()

    @Provides
    fun provideLyricsCacheDao(database: ZuneDatabase): LyricsCacheDao = database.lyricsCacheDao()

    @Provides
    fun provideFollowedArtistDao(database: ZuneDatabase): FollowedArtistDao =
        database.followedArtistDao()

    @Provides
    fun provideVideoIdMappingDao(database: ZuneDatabase): VideoIdMappingDao =
        database.videoIdMappingDao()

    @Provides
    fun providePodcastDao(database: ZuneDatabase): PodcastDao = database.podcastDao()
}
