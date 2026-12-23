package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.inference.XSearchParams
import javax.inject.Inject

class BuildXQueryUseCase
    @Inject
    constructor() {
        operator fun invoke(params: XSearchParams): String {
            val parts = mutableListOf<String>()
            addTerms(parts = parts, params = params)
            addAnyKeywords(parts = parts, params = params)
            addExclusionsAndUserFilters(parts = parts, params = params)
            addContentFilters(parts = parts, params = params)
            addReplyFilter(parts = parts, params = params)

            val query = parts.joinToString(" ").trim()

            // Conjunction-required safeguard: operators like has:media cannot be used alone.
            // We ensure at least one standalone operator is present.
            if (!hasStandaloneOperator(params) && query.isNotEmpty()) {
                require(false) {
                    "X search requires at least one standalone operator " +
                        "(keyword, phrase, hashtag, mention, or user filter) when using conjunction-required filters."
                }
            }

            return query
        }

        /** Adds the free-text terms: query, keywords, quoted phrases, hashtags, and mentions. */
        private fun addTerms(
            parts: MutableList<String>,
            params: XSearchParams,
        ) {
            params.query
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { parts.add(it) }
            params.keywords?.forEach { parts.add(it.trim()) }
            params.phrases?.forEach { parts.add("\"${it.trim()}\"") }
            params.hashtags?.forEach { parts.add("#${it.trim().removePrefix("#")}") }
            params.mentions?.forEach { parts.add("@${it.trim().removePrefix("@")}") }
        }

        /** Adds the parenthesized OR group for `any_keywords`, when supplied. */
        private fun addAnyKeywords(
            parts: MutableList<String>,
            params: XSearchParams,
        ) {
            val anyKeywords = params.any_keywords
            if (!anyKeywords.isNullOrEmpty()) {
                val orPart = anyKeywords.joinToString(" OR ") { it.trim() }
                parts.add("($orPart)")
            }
        }

        /** Adds excluded keywords and the `from:` / `to:` user filters. */
        private fun addExclusionsAndUserFilters(
            parts: MutableList<String>,
            params: XSearchParams,
        ) {
            params.exclude_keywords?.forEach { parts.add("-${it.trim()}") }

            params.from_user
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { parts.add("from:${it.removePrefix("@")}") }
            params.to_user
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { parts.add("to:${it.removePrefix("@")}") }
        }

        /** Adds the `has:` / place / language content filters. */
        private fun addContentFilters(
            parts: MutableList<String>,
            params: XSearchParams,
        ) {
            if (params.has_geo) parts.add("has:geo")
            if (params.has_media) parts.add("has:media")

            params.place_country
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { parts.add("place_country:$it") }

            if (params.has_images) parts.add("has:images")
            if (params.has_videos) parts.add("has:videos")
            if (params.has_links) parts.add("has:links")

            params.language
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { parts.add("lang:$it") }
        }

        /** Adds `-is:reply` unless replies are included, targeted, or already filtered explicitly. */
        private fun addReplyFilter(
            parts: MutableList<String>,
            params: XSearchParams,
        ) {
            val isToUserSearch = params.to_user?.trim()?.isNotEmpty() == true
            val hasExplicitReplyFilter = params.query?.contains("is:reply", ignoreCase = true) == true
            if (!params.include_replies && !isToUserSearch && !hasExplicitReplyFilter) {
                parts.add("-is:reply")
            }
        }

        /** Whether any standalone operator (usable alone, not conjunction-required) was supplied. */
        private fun hasStandaloneOperator(params: XSearchParams): Boolean =
            params.query?.isNotEmpty() == true ||
                params.keywords?.isNotEmpty() == true ||
                params.any_keywords?.isNotEmpty() == true ||
                params.phrases?.isNotEmpty() == true ||
                params.hashtags?.isNotEmpty() == true ||
                params.mentions?.isNotEmpty() == true ||
                params.from_user?.isNotEmpty() == true ||
                params.to_user?.isNotEmpty() == true
    }
