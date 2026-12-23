package com.browntowndev.enclave.domain.model.inference

internal object XMediaToolDefinitions {
    @Suppress("MaxLineLength")
    val X_SEARCH =
        ToolDefinition(
            name = "search_x_recent",
            categories = listOf(ToolCategory.X),
            description = "Search for recent posts on X (Twitter). Returns a ranked list of high-impact posts matching the query. Use this to find trending topics, recent events, or public sentiment on X. Results include post text, author information, engagement metrics (impact_score), and media metadata where available. Pruned to surface the most relevant and high-engagement content.",
            parametersClass = XSearchParams::class,
            displayName = "Searching X...",
            catalogAliases = listOf("x_search"),
            schemaDefaults =
                mapOf(
                    "keywords" to ToolDefaultValue.EmptyList,
                    "any_keywords" to ToolDefaultValue.EmptyList,
                    "exclude_keywords" to ToolDefaultValue.EmptyList,
                    "phrases" to ToolDefaultValue.EmptyList,
                    "hashtags" to ToolDefaultValue.EmptyList,
                    "mentions" to ToolDefaultValue.EmptyList,
                    "query" to ToolDefaultValue.Text(""),
                    "has_geo" to ToolDefaultValue.Flag(false),
                    "has_media" to ToolDefaultValue.Flag(false),
                    "has_images" to ToolDefaultValue.Flag(false),
                    "has_videos" to ToolDefaultValue.Flag(false),
                    "has_links" to ToolDefaultValue.Flag(false),
                    "language" to ToolDefaultValue.Text("en"),
                    "sort_order" to ToolDefaultValue.Text("relevancy"),
                ),
        )

    val GENERATE_IMAGE =
        ToolDefinition(
            name = "generate_image",
            categories = listOf(ToolCategory.MEDIA),
            description = "Generate an image from a text description.",
            parametersClass = GenerateImageToolParams::class,
            displayName = "Generating Image...",
            reproducible = false,
        )

    val GENERATE_VIDEO =
        ToolDefinition(
            name = "generate_video",
            categories = listOf(ToolCategory.MEDIA),
            description = "Generate a video from a text description.",
            parametersClass = GenerateVideoToolParams::class,
            displayName = "Generating Video...",
            reproducible = false,
        )

    val GENERATE_MUSIC =
        ToolDefinition(
            name = "generate_music",
            categories = listOf(ToolCategory.MEDIA),
            description = "Generate music from a text description.",
            parametersClass = GenerateMusicToolParams::class,
            displayName = "Generating Music...",
            reproducible = false,
        )

    val X_GET_THREAD =
        ToolDefinition(
            name = "x_get_thread",
            categories = listOf(ToolCategory.X, ToolCategory.X_COMPANION),
            description =
                "Fetch a tweet by URL or ID. Returns requested_post (the exact post from the link) and " +
                    "ancestor_posts (the full chain of posts it replies to, oldest first). " +
                    "data contains both in chronological order. anchor_tweet_id marks the linked post.",
            parametersClass = XGetThreadParams::class,
            displayName = "Reading X Thread...",
            disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
        )

    val X_TRENDING =
        ToolDefinition(
            name = "x_trending",
            categories = listOf(ToolCategory.X, ToolCategory.X_COMPANION),
            description = "Get trending topics for a specific location.",
            parametersClass = XTrendingParams::class,
            displayName = "Checking X Trends...",
            disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
        )

    val X_USER_TWEETS =
        ToolDefinition(
            name = "x_user_tweets",
            categories = listOf(ToolCategory.X, ToolCategory.X_COMPANION),
            description =
                "Retrieve a user's posts in reverse-chronological order (newest first). " +
                    "Use max_results for page size (5–100, default 10). For page 2+, pass both " +
                    "next_token and pagination_source from the prior response (timeline or search). " +
                    "A null next_token means no further pages. search_text filters by keyword (search API).",
            parametersClass = XUserTweetsParams::class,
            displayName = "Searching X User's Tweets...",
            // ENC-975: pins the hint's "list a user's recent tweets" activation term
            // to this tool over search_x_recent at shipped BM25 thresholds.
            catalogAliases = listOf("list_user_tweets"),
            disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
        )

    val X_MENTION_SEARCH =
        ToolDefinition(
            name = "x_mention_search",
            categories = listOf(ToolCategory.X, ToolCategory.X_COMPANION),
            description = "Search mentions of a specific user.",
            parametersClass = XMentionSearchParams::class,
            displayName = "Searching X Mentions...",
            disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
        )
}
