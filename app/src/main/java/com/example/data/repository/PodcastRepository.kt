package com.example.data.repository

import com.example.data.local.database.FollowedPodcastEntity
import com.example.data.local.database.PodcastDao
import com.example.data.local.database.PodcastEpisodeProgressEntity
import com.example.data.local.database.ZuneDatabase
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.domain.model.PodcastEpisode
import com.example.domain.model.PodcastEpisodeProgress
import com.example.domain.model.PodcastHomeSection
import com.example.domain.model.PodcastShow
import com.example.domain.model.PodcastShowDetail
import com.example.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Repositorio compartido e independiente del skin para podcasts de YouTube Music.
 * Gestiona programas seguidos, progreso persistido de episodios y consultas en vivo.
 */
@Singleton
class PodcastRepository @Inject constructor(
    private val podcastDao: PodcastDao,
    private val youTubeMusicClient: YouTubeMusicClient
) {

    fun observeFollowedPodcasts(): Flow<List<PodcastShow>> {
        return podcastDao.observeFollowedPodcasts(ZuneDatabase.SHARED_ACCOUNT_KEY).map { list ->
            list.map { it.toDomain() }
        }
    }

    fun observeIsFollowed(browseId: String): Flow<Boolean> {
        return podcastDao.observeIsFollowed(browseId.trim(), ZuneDatabase.SHARED_ACCOUNT_KEY)
    }

    fun observeContinueListening(limit: Int = 20): Flow<List<PodcastEpisodeProgress>> {
        return podcastDao.observeContinueListening(limit).map { list ->
            list.map { it.toDomain() }
        }
    }

    fun observeAllEpisodeProgress(): Flow<Map<String, PodcastEpisodeProgress>> {
        return podcastDao.observeAllEpisodeProgress().map { list ->
            list.associate { it.episodeId to it.toDomain() }
        }
    }

    suspend fun getSavedPositionMs(episodeId: String): Long = withContext(Dispatchers.IO) {
        val cleanId = episodeId.trim().removePrefix("ytm:")
        if (cleanId.isEmpty()) return@withContext 0L
        val saved = podcastDao.getEpisodeProgress(cleanId) ?: return@withContext 0L
        if (saved.isCompleted) return@withContext 0L
        if (saved.durationMs > 0L && saved.positionMs >= saved.durationMs - COMPLETED_THRESHOLD_MS) {
            return@withContext 0L
        }
        if (saved.positionMs < MIN_RESUME_POSITION_MS) 0L else saved.positionMs
    }

    suspend fun saveEpisodeProgress(
        track: Track,
        positionMs: Long,
        durationMs: Long,
        forceCompleted: Boolean = false
    ) = withContext(Dispatchers.IO) {
        if (!track.isPodcastEpisode) return@withContext
        val episodeId = track.videoId?.trim()?.takeIf { it.isNotBlank() }
            ?: track.id.removePrefix("ytm:").trim()
        if (episodeId.isEmpty()) return@withContext

        val safeDuration = durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(0L)
        val clampedPos = positionMs.coerceAtLeast(0L).let { pos ->
            if (safeDuration > 0L) pos.coerceAtMost(safeDuration) else pos
        }
        val completed = forceCompleted ||
            (safeDuration > 30_000L && clampedPos >= safeDuration - COMPLETED_THRESHOLD_MS)

        if (!completed && clampedPos < MIN_SAVE_POSITION_MS) {
            return@withContext
        }

        val entity = PodcastEpisodeProgressEntity(
            episodeId = episodeId,
            showBrowseId = track.podcastShowId.orEmpty(),
            showTitle = track.podcastShowTitle.orEmpty().ifBlank { track.artist },
            title = track.title,
            artworkUrl = track.artworkUri,
            positionMs = if (completed) 0L else clampedPos,
            durationMs = safeDuration,
            updatedAtEpochMs = System.currentTimeMillis(),
            isCompleted = completed
        )
        podcastDao.upsertEpisodeProgress(entity)
    }

    suspend fun clearEpisodeProgress(episodeId: String) = withContext(Dispatchers.IO) {
        val cleanId = episodeId.trim().removePrefix("ytm:")
        if (cleanId.isNotEmpty()) {
            podcastDao.deleteEpisodeProgress(cleanId)
        }
    }

    suspend fun toggleFollowPodcast(show: PodcastShow): Boolean = withContext(Dispatchers.IO) {
        val browseId = show.browseId.trim()
        if (browseId.isEmpty()) return@withContext false
        val currentlyFollowed = podcastDao.isFollowedOnce(browseId, ZuneDatabase.SHARED_ACCOUNT_KEY)
        if (currentlyFollowed) {
            podcastDao.deleteFollowedPodcast(browseId, ZuneDatabase.SHARED_ACCOUNT_KEY)
            false
        } else {
            podcastDao.upsertFollowedPodcast(
                FollowedPodcastEntity(
                    browseId = browseId,
                    accountKey = ZuneDatabase.SHARED_ACCOUNT_KEY,
                    title = show.title,
                    author = show.author,
                    description = show.description,
                    artworkUrl = show.artworkUrl,
                    episodeCountText = show.episodeCountText,
                    followedAt = System.currentTimeMillis()
                )
            )
            true
        }
    }

    suspend fun searchPodcastsAndEpisodes(
        query: String
    ): Result<Pair<List<PodcastShow>, List<PodcastEpisode>>> = withContext(Dispatchers.IO) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) {
            return@withContext Result.success(emptyList<PodcastShow>() to emptyList())
        }
        try {
            coroutineScope {
                val showsDeferred = async { youTubeMusicClient.searchPodcastShows(cleaned) }
                val episodesDeferred = async { youTubeMusicClient.searchPodcastEpisodes(cleaned) }
                val showsResult = showsDeferred.await()
                val episodesResult = episodesDeferred.await()

                val shows = showsResult.getOrNull().orEmpty()
                val episodes = episodesResult.getOrNull().orEmpty()
                if (shows.isEmpty() && episodes.isEmpty()) {
                    val failure = showsResult.exceptionOrNull() ?: episodesResult.exceptionOrNull()
                    if (failure != null) {
                        return@coroutineScope Result.failure(failure)
                    }
                }
                Result.success(shows to episodes)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    suspend fun fetchPodcastHomeSections(): Result<List<PodcastHomeSection>> =
        withContext(Dispatchers.IO) {
            youTubeMusicClient.fetchPodcastHomeSections()
        }

    suspend fun fetchPodcastShowDetail(show: PodcastShow): Result<PodcastShowDetail> =
        withContext(Dispatchers.IO) {
            val isFollowed = podcastDao.isFollowedOnce(
                show.browseId.trim(),
                ZuneDatabase.SHARED_ACCOUNT_KEY
            )
            youTubeMusicClient.fetchPodcastShowDetail(show).map { (resolvedShow, episodes) ->
                PodcastShowDetail(
                    show = resolvedShow.copy(isFollowed = isFollowed),
                    episodes = episodes,
                    isFollowed = isFollowed
                )
            }
        }

    private fun FollowedPodcastEntity.toDomain(): PodcastShow {
        return PodcastShow(
            browseId = browseId,
            title = title,
            author = author,
            description = description,
            artworkUrl = artworkUrl,
            episodeCountText = episodeCountText,
            isFollowed = true
        )
    }

    private fun PodcastEpisodeProgressEntity.toDomain(): PodcastEpisodeProgress {
        return PodcastEpisodeProgress(
            episodeId = episodeId,
            showBrowseId = showBrowseId,
            showTitle = showTitle,
            title = title,
            artworkUrl = artworkUrl,
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAtEpochMs = updatedAtEpochMs,
            isCompleted = isCompleted
        )
    }

    companion object {
        private const val MIN_SAVE_POSITION_MS = 3_000L
        private const val MIN_RESUME_POSITION_MS = 5_000L
        private const val COMPLETED_THRESHOLD_MS = 15_000L
    }
}
