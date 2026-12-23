package com.browntowndev.enclave.core.infrastructure.data.repository

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class XPublicMetrics(
    val retweet_count: Int = 0,
    val reply_count: Int = 0,
    val like_count: Int = 0,
    val quote_count: Int = 0,
    val bookmark_count: Int = 0,
    val impression_count: Int = 0,
)

@Serializable
data class XMedia(
    val media_key: String,
    val type: String,
    val url: String? = null,
    val alt_text: String? = null,
)

@Serializable
data class XPost(
    val id: String,
    val text: String,
    val author_id: String? = null,
    /** Display name from the author's profile. */
    val user_name: String? = null,
    /** Screen name without @ (e.g. elonmusk). */
    val username: String? = null,
    val url: String? = null,
    val created_at: String? = null,
    val metrics: XPublicMetrics? = null,
    val media: List<XMedia>? = null,
    val urls: List<String>? = null,
    val type: String? = null,
    val impact_score: Double = 0.0,
    val is_anchor: Boolean = false,
)

/**
 * Pure mapper for X recent-search response bodies (ENC-1165). The HTTP
 * call itself lives in [ProvidedSearchRepository] (the `providedXSearch`
 * function branches BYOK-vault vs Provided server-side); this class only
 * ranks/filters the returned body, exactly as the direct path did.
 * Thread/trends/user-timeline lookups have no Provided function and were
 * removed with their executors — named gap in ENC-1165.
 */
@Singleton
open class XSearchRepository
    @Inject
    constructor() {
        private data class ResolvedAuthor(
            val displayName: String,
            val username: String?,
            val statusUrl: String,
        )

        companion object {
            private val json = Json { ignoreUnknownKeys = true }

            const val MAX_POSTS_PER_AUTHOR = 2
            const val MAX_TOTAL_POSTS = 12
        }

        internal open fun mapResponse(body: String): String {
            val response = xApiJson.decodeFromString<XSearchResponse>(body)
            val tweets = response.data ?: return json.encodeToString(emptyList<XPost>())

            val usersMap =
                response.includes
                    ?.users
                    .orEmpty()
                    .associateBy { it.id }
            val mediaMap = response.includes?.media?.associateBy { it.media_key } ?: emptyMap()

            val seenTexts = mutableSetOf<String>()
            val now = Instant.now()

            val posts =
                tweets
                    .mapNotNull { tweet ->
                        mapTweetToPost(
                            tweet = tweet,
                            usersMap = usersMap,
                            mediaMap = mediaMap,
                            now = now,
                            seenTexts = seenTexts,
                        )
                    }.sortedByDescending { it.impact_score }

            val distinctPosts = mutableListOf<XPost>()
            val authorCounts = mutableMapOf<String, Int>()

            for (post in posts) {
                val authorId = post.author_id ?: "unknown"
                val count = authorCounts.getOrDefault(authorId, 0)
                if (count < MAX_POSTS_PER_AUTHOR) {
                    distinctPosts.add(post)
                    authorCounts[authorId] = count + 1
                }
                if (distinctPosts.size >= MAX_TOTAL_POSTS) break
            }

            return json.encodeToString(distinctPosts)
        }

        private fun mapTweetToPost(
            tweet: XTweet,
            usersMap: Map<String, XUser>,
            mediaMap: Map<String, XMedia>,
            now: Instant,
            seenTexts: MutableSet<String>,
        ): XPost? {
            val engagementScore = XPostScoring.calculateEngagementScore(tweet.public_metrics)
            if (
                shouldSkipForDiscovery(
                    text = tweet.text,
                    metrics = tweet.public_metrics,
                    engagementScore = engagementScore,
                    seenTexts = seenTexts,
                )
            ) {
                return null
            }

            val user = usersMap[tweet.author_id]
            val impactScore = XPostScoring.calculateImpactScore(tweet, user, engagementScore, now)
            val media = tweet.attachments?.media_keys?.mapNotNull { mediaMap[it] }
            val urls = tweet.entities?.urls?.map { it.expanded_url }
            val type = tweet.referenced_tweets?.firstOrNull()?.type
            val author = resolveAuthor(user, tweet.id)

            return XPost(
                id = tweet.id,
                text = tweet.text,
                author_id = tweet.author_id,
                user_name = author.displayName,
                username = author.username,
                url = author.statusUrl,
                created_at = tweet.created_at,
                metrics = tweet.public_metrics,
                media = media,
                urls = urls,
                type = type,
                impact_score = impactScore,
            )
        }

        private fun shouldSkipForDiscovery(
            text: String,
            metrics: XPublicMetrics?,
            engagementScore: Double,
            seenTexts: MutableSet<String>,
        ): Boolean {
            if (XPostScoring.isSpam(text, metrics, engagementScore)) return true
            val normalized = XPostScoring.normalizeText(text)
            return normalized.length >= XPostScoring.MIN_TEXT_DEDUPE_LENGTH && !seenTexts.add(normalized)
        }

        private fun resolveAuthor(
            user: XUser?,
            tweetId: String,
        ): ResolvedAuthor {
            val handle = user?.username?.takeIf { it.isNotBlank() }
            val displayName = user?.name?.takeIf { it.isNotBlank() } ?: handle ?: "Unknown user"
            val statusUrl =
                if (!handle.isNullOrBlank()) {
                    "https://x.com/$handle/status/$tweetId"
                } else {
                    "https://x.com/i/status/$tweetId"
                }
            return ResolvedAuthor(
                displayName = displayName,
                username = handle,
                statusUrl = statusUrl,
            )
        }
    }
