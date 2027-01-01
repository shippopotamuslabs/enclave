package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.testing.GitHubPrFixtures

internal fun listJson(vararg summaries: String): String =
    """
    {"session_id":"${GitHubPrFixtures.SESSION_ID}","repo":"${GitHubPrFixtures.REPO_SLUG}","head_branch":"${GitHubPrFixtures.HEAD_BRANCH}","pull_requests":[${summaries.joinToString(
        ",",
    )}]}
    """.trimIndent()

internal fun emptyListJson(): String =
    """
    {"session_id":"${GitHubPrFixtures.EMPTY_SESSION_ID}","repo":"${GitHubPrFixtures.REPO_SLUG}","head_branch":"${GitHubPrFixtures.HEAD_BRANCH}","pull_requests":[]}
    """.trimIndent()

internal fun summaryJson(
    number: Int = 42,
    state: String = "open",
    draft: Boolean = false,
    merged: Boolean = false,
    additions: Int = 0,
    deletions: Int = 0,
): String =
    """{"number":$number,"title":"Ready","state":"$state","draft":$draft,"merged":$merged,"html_url":"https://github.com/shippopotamuslabs/enclave/pull/$number","author":"octocat","base_ref":"main","head_ref":"${GitHubPrFixtures.HEAD_BRANCH}","head_sha":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","additions":$additions,"deletions":$deletions}"""

internal fun detailJson(
    number: Int = 42,
    mergeable: Boolean,
    mergeBlockReason: String,
    state: String = "open",
    merged: Boolean = false,
    draft: Boolean = false,
): String {
    val diff = "@@ -1,3 +1,3 @@\\n # Enclave\\n-old line\\n+new line\\n"
    return """
        {"number":$number,"title":"Ready","state":"$state","draft":$draft,"merged":$merged,"html_url":"https://github.com/shippopotamuslabs/enclave/pull/$number","author":"octocat","base_ref":"main","head_ref":"${GitHubPrFixtures.HEAD_BRANCH}","head_sha":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","session_id":"${GitHubPrFixtures.SESSION_ID}","repo":"${GitHubPrFixtures.REPO_SLUG}","body":"Slice 1","body_truncated":false,"body_max_bytes":65536,"base_sha":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","mergeable":$mergeable,"mergeable_state":"clean","merge_block_reason":$mergeBlockReason,"checks":{"overall":"passing","available":true,"truncated":false,"runs":[{"name":"unit-tests","status":"completed","conclusion":"success"}]},"review":{"decision":"approved","conversation_count":1,"unresolved_conversation_count":0,"reviews":[]},"truncated":false,"file_max_bytes":65536,"total_max_bytes":524288,"files":[{"path":"README.md","old_path":null,"status":"modified","additions":1,"deletions":1,"binary":false,"diff":"$diff","truncated":false}]}
        """.trimIndent()
}

internal fun mergeJson(): String =
    """
    {"ok":true,"merged":true,"sha":"cccccccccccccccccccccccccccccccccccccccc","message":"Pull Request successfully merged","pull_request":${detailJson(
        mergeable = false,
        mergeBlockReason = "\"already_merged\"",
        state = "merged",
        merged = true,
    )}}
    """.trimIndent()
