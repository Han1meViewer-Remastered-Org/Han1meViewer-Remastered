package com.yenaly.han1meviewer.logic.parser

import android.annotation.SuppressLint
import android.util.Log
import com.yenaly.han1meviewer.logic.exception.ParseException
import com.yenaly.han1meviewer.logic.model.PostedComment
import com.yenaly.han1meviewer.logic.model.VideoComments
import com.yenaly.han1meviewer.logic.state.WebsiteState
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

@SuppressLint("BuildListAdds")
internal fun parseComments(body: String): WebsiteState<VideoComments> {
val jsonObject = JSONObject(body)
if (!jsonObject.has("comments") || jsonObject.isNull("comments")) {
    throw ParseException("comments field missing or null")
}
val commentBody = jsonObject.get("comments").toString()
val parseBody = Jsoup.parse(commentBody).body()
val csrfToken = parseBody.selectFirst(HtmlSelectors.CSRF_TOKEN)?.attr("value")
val currentUserId = parseBody.selectFirst("input[name=comment-user-id]")?.attr("value")
val allCommentsClass = parseBody.getElementById("comment-start")
val groups = groupTopLevelComments(allCommentsClass)
val deduplicated = parseCommentGroups(groups)
val sentinel = parseBody.getElementById("comment-scroll-sentinel")
val nextOffset = sentinel
    ?.takeIf { it.attr("data-has-more") == "1" }
    ?.attr("data-next-offset")?.toIntOrNull()
Log.d("commentList", deduplicated.toString())
return WebsiteState.Success(
    VideoComments(
        deduplicated,
        currentUserId,
        csrfToken,
        nextOffset
    )
)
}

internal fun parseCommentsPage(body: String): WebsiteState<VideoComments> {
    val jsonObject = JSONObject(body)
    val itemsHtml = if (jsonObject.isNull("items_html")) "" else jsonObject.optString("items_html")
    val groups = Jsoup.parse(itemsHtml).body().children()
        .filter { it.hasClass("comment-item-block") }
    val comments = parseCommentGroups(groups)
    val nextOffset = if (jsonObject.optBoolean("has_more", false)) {
        jsonObject.optInt("next_offset", -1).takeIf { it >= 0 }
    } else null
    return WebsiteState.Success(VideoComments(comments, nextOffset = nextOffset))
}

/** createComment 响应里的 single_video_comment 是新评论的 HTML。 */
internal fun parsePostedComment(body: String): PostedComment = runCatching {
    val json = JSONObject(body)
    val count = json.optInt("comment_count", -1).takeIf { it >= 0 }
    val block = Jsoup.parse(json.optString("single_video_comment")).body()
        .selectFirst(".comment-item-block")
    val comment = block?.let { runCatching { parseCommentGroups(listOf(it)).firstOrNull() }.getOrNull() }
    PostedComment(comment, count)
}.getOrDefault(PostedComment())

private fun parseCommentGroups(groups: List<Element>): MutableList<VideoComments.VideoComment> {
val commentList = mutableListOf<VideoComments.VideoComment>()
var skippedCount = 0

groups.forEach { child: Element ->
    try {
        val avatarUrl = child.selectFirst("img")?.absUrl("src")
            .throwIfParseNull("comments", "avatarUrl")
        val textClass = child.getElementsByClass("comment-index-text")
        val nameAndDateClass = textClass.firstOrNull()
        val username = nameAndDateClass?.selectFirst("a")?.ownText()?.trim()
            .throwIfParseNull("comments", "username")
        val date = nameAndDateClass?.selectFirst("span")?.ownText()?.trim()
            .throwIfParseNull("comments", "date")
        val content = textClass.getOrNull(1)?.text()
            .throwIfParseNull("comments", "content")
        val hasMoreReplies = child.ownReplyButton() != null
        val thumbUp = child.getElementById("comment-like-form-wrapper")
            ?.select("span[style]")?.getOrNull(1)
            ?.text()?.toIntOrNull()
        val id = child.commentThreadId()

        val foreignId = child.getElementById("foreign_id")?.attr("value")
        val isPositive = child.getElementById("is_positive")?.attr("value")
        val likeUserId = child.selectFirst("input[name=comment-like-user-id]")?.attr("value")
        val commentLikesCount =
            child.selectFirst("input[name=comment-likes-count]")?.attr("value")
        val commentLikesSum = child.selectFirst("input[name=comment-likes-sum]")?.attr("value")
        val likeCommentStatus =
            child.selectFirst("input[name=like-comment-status]")?.attr("value")
        val unlikeCommentStatus =
            child.selectFirst("input[name=unlike-comment-status]")?.attr("value")

        val post = VideoComments.VideoComment.POST(
            foreignId.logIfParseNull("comments", "foreignId", loginNeeded = true),
            isPositive == "1",
            likeUserId,
            commentLikesCount?.toIntOrNull().logIfParseNull(
                "comments",
                "commentLikesCount", loginNeeded = true
            ),
            commentLikesSum?.toIntOrNull().logIfParseNull(
                "comments",
                "commentLikesSum", loginNeeded = true
            ),
            likeCommentStatus == "1",
            unlikeCommentStatus == "1",
        )
        val regex = """\d+""".toRegex()
        val replyCountText = child.ownReplyButton()?.text().orEmpty()
        val replyCount = regex.find(replyCountText)?.value?.toIntOrNull()
        val reportRedirectUrl = ""
        val reportableId = child.select("span.report-btn").first()?.attr("data-reportable-id")
        val reportableType = child.select("span.report-btn").first()?.attr("data-reportable-type")

        commentList.add(
            VideoComments.VideoComment(
                avatar = avatarUrl, username = username, date = date,
                content = content, hasMoreReplies = hasMoreReplies, replyCount = replyCount,
                thumbUp = thumbUp.logIfParseNull("comments", "thumbUp"),
                id = id.logIfParseNull("comments", "id"),
                isChildComment = false, post = post,
                redirectUrl = reportRedirectUrl, reportableId = reportableId, reportableType = reportableType
            )
        )
    } catch (_: ParseException) {
        skippedCount++
        Log.d("comments", "skip a top-level comment block that does not match the comment markup")
    }
}
if (groups.isNotEmpty() && commentList.isEmpty() && skippedCount > 0) {
    throw ParseException("all top-level comment blocks failed to parse")
}
return commentList.distinctBy { it.stableKey }.toMutableList()
}

internal fun parseCommentReplies(body: String): WebsiteState<VideoComments> {
val jsonObject = JSONObject(body)
val replyBody = jsonObject.replyHtml()
val replyList = mutableListOf<VideoComments.VideoComment>()
val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Element, Boolean>())
val parseBody = Jsoup.parse(replyBody).body()
val roots = parseBody.select("div[id^=reply-start]").filter { start ->
    start.parents().none { it.id().startsWith("reply-start") }
}
val sources = roots.ifEmpty { listOf(parseBody) }
sources.forEach { collectReplies(it, replyList, visited) }
return WebsiteState.Success(VideoComments(replyList.distinctBy { it.stableKey }.toMutableList()))
}

/**
 * 新页面里每条评论是一整块 comment-item-block，块里都带 reply-section-wrapper。
 * 若仍按旧的 4 节点切分，后面的评论会被当成回复区并进第一条，
 * 列表只剩一条，回复条数和真正请求的评论也会对不上。
 *
 * 旧页面没有这种整块结构：没有子回复的评论是 4 个连续节点。
 * 有子回复时，回复区会再多出一个 reply-section-wrapper。
 */
private fun groupTopLevelComments(parent: Element?): List<Element> {
    val children = parent?.children()?.toList() ?: return emptyList()
    if (children.isEmpty()) return emptyList()
    val blocks = children.filter { it.hasClass("comment-item-block") }
    if (blocks.isNotEmpty()) return blocks
    val groups = mutableListOf<Element>()
    var index = 0
    while (index < children.size) {
        val group = Element("div")
        repeat(minOf(4, children.size - index)) {
            group.appendChild(children[index++])
        }
        while (index < children.size && children[index].isTrailingReplyNode()) {
            group.appendChild(children[index++])
        }
        groups.add(group)
    }
    return groups
}

/**
 * 回复区有时会把已经展开的子回复和「查看 N 则回复」放在同一个兄弟节点里。
 * 那个节点里也有 comment-index-text。若因此把它当成下一条评论的开头，
 * 按钮上的条数会留在错误的评论上，点进去请求到的是一条没有回复的评论。
 */
private fun Element.isTrailingReplyNode(): Boolean {
    if (hasClass("comment-item-block")) return false
    if (id().startsWith("reply-section-wrapper") || id().startsWith("reply-start")) return true
    if (className().startsWith("load-replies-btn")) return true
    return selectFirst("[id^=reply-section-wrapper], [id^=reply-start], [class^=load-replies-btn], .load-replies-btn") != null
}

/**
 * 只取这条评论自己的回复按钮。回复区展开后，里面还可能嵌着另一条评论的按钮。
 */
private fun Element.ownReplyButton(): Element? =
    select("[class^=load-replies-btn], .load-replies-btn").firstOrNull { button ->
        button.parents().none { parent ->
            parent !== this && parent.hasClass("comment-item-block")
        }
    }

/**
 * 条数显示在按钮上，请求要用这个按钮对应的评论串。
 * 先用评论块自己的编号和回复区，再看自己的按钮，避免嵌进去的子回复按钮把 id 换成另一条评论。
 */
private fun Element.commentThreadId(): String? {
    numericAttr(this, "data-comment-id")?.let { return it }
    wrapperId(this)?.let { return it }
    val button = ownReplyButton()
    if (button != null) {
        numericAttr(button, "data-comment-id")?.let { return it }
        numericAttr(button, "data-commentid")?.let { return it }
        numericAttr(button, "data-id")?.let { return it }
        numericAttr(button, "data-reply-comment-id")?.let { return it }
        val action = listOf(
            button.attr("onclick"),
            button.attr("data-url"),
            button.attr("href"),
        ).joinToString(" ")
        Regex("""(?:loadReplies|reply-comment-id|comment_id|comment-id)\D+(\d+)""")
            .find(action)
            ?.groupValues
            ?.getOrNull(1)
            ?.let { return it }
        generateSequence(button) { it.parent() }
            .firstNotNullOfOrNull { node ->
                node.id()
                    .takeIf { it.startsWith("reply-section-wrapper-") }
                    ?.substringAfter("reply-section-wrapper-")
                    ?.takeIf { it.isNotBlank() }
            }
            ?.let { return it }
    }
    return wrapperId(this)
}

private fun numericAttr(element: Element, name: String): String? =
    element.attr(name).takeIf { value -> value.isNotBlank() && value.all { it.isDigit() } }

private fun wrapperId(element: Element?): String? {
    if (element == null) return null
    val carrier = if (element.id().startsWith("reply-section-wrapper-")) {
        element
    } else {
        element.select("[id^=reply-section-wrapper-]").firstOrNull { wrapper ->
            wrapper.parents().none { parent ->
                parent !== element && parent.hasClass("comment-item-block")
            }
        }
    } ?: return null
    return carrier.id().substringAfter("reply-section-wrapper-").takeIf { it.isNotBlank() }
}

private fun JSONObject.replyHtml(): String {
    if (!has("replies") || isNull("replies")) return ""
    val value = get("replies")
    if (value is JSONObject) {
        listOf("html", "content", "comments", "replies").forEach { key ->
            if (value.has(key) && !value.isNull(key)) return value.get(key).toString()
        }
    }
    return value.toString()
}

private fun collectReplies(
    root: Element,
    out: MutableList<VideoComments.VideoComment>,
    visited: MutableSet<Element>,
) {
    if (!visited.add(root)) return
    val children = root.children()
    if (children.isEmpty()) return
    val before = out.size
    // 新版回复是一条一个 div[data-reply-id]，点赞表单也在同一个节点里。
    val replyBlocks = children.filter { it.hasAttr("data-reply-id") }
    if (replyBlocks.isNotEmpty()) {
        replyBlocks.forEach { block ->
            appendReply(out, block, block, block.attr("data-reply-id").takeIf { it.isNotBlank() })
            block.select("div[id^=reply-start]").forEach { collectReplies(it, out, visited) }
        }
        return
    }
    val wrapped = children.filter { child ->
        child.selectFirst("img") != null &&
            child.getElementsByClass("comment-index-text").isNotEmpty()
    }
    if (wrapped.isNotEmpty()) {
        wrapped.forEach { block ->
            if (block.id().startsWith("reply-start")) {
                collectReplies(block, out, visited)
                return@forEach
            }
            val sibling = block.nextElementSibling()
            val post = if (sibling != null &&
                sibling.selectFirst("img") != null &&
                sibling.getElementsByClass("comment-index-text").isNotEmpty()
            ) {
                block
            } else {
                sibling ?: block
            }
            appendReply(out, block, post)
            block.select("div[id^=reply-start]").forEach { collectReplies(it, out, visited) }
        }
        if (out.size > before) return
    }
    var index = 0
    while (index < children.size) {
        val basic = children[index]
        if (basic.id().startsWith("reply-start") || basic.selectFirst("div[id^=reply-start]") != null &&
            basic.selectFirst(".comment-index-text") == null
        ) {
            if (basic.id().startsWith("reply-start")) {
                collectReplies(basic, out, visited)
            } else {
                basic.select("div[id^=reply-start]").forEach { collectReplies(it, out, visited) }
            }
            index++
            continue
        }
        val post = children.getOrNull(index + 1)
        appendReply(out, basic, post)
        basic.select("div[id^=reply-start]").forEach { collectReplies(it, out, visited) }
        post?.select("div[id^=reply-start]")?.forEach { collectReplies(it, out, visited) }
        index += 2
    }
    // 回复有时和一级评论一样，是连续的兄弟节点，不是两两成对的包裹层。
    if (out.size == before) {
        groupTopLevelComments(root).forEach { group ->
            appendReply(out, group, group)
        }
    }
}

private fun appendReply(
    out: MutableList<VideoComments.VideoComment>,
    basicClass: Element?,
    postClass: Element?,
    replyId: String? = null,
) {
    if (basicClass == null) return
    try {
        val avatarUrl = basicClass.selectFirst("img")?.absUrl("src")
            .throwIfParseNull("commentReply", "avatarUrl")
        val textClass = basicClass.getElementsByClass("comment-index-text")
        val nameAndDateClass = textClass.firstOrNull()
        val username = nameAndDateClass?.selectFirst("a")?.ownText()?.trim()
            .throwIfParseNull("commentReply", "name")
        val date = nameAndDateClass?.selectFirst("span")?.ownText()?.trim()
            .throwIfParseNull("commentReply", "date")
        val content = textClass.getOrNull(1)?.text()
            .throwIfParseNull("commentReply", "content")
        val thumbUp = if (replyId != null) {
            postClass?.selectFirst("input[name=comment-likes-count]")
                ?.attr("value")?.trim()?.toIntOrNull()
                ?: postClass?.select("span")
                    ?.firstOrNull { it.text().trim() == "thumb_up" }
                    ?.nextElementSibling()
                    ?.text()?.trim()?.toIntOrNull()
        } else {
            postClass
                ?.select("span[style]")?.getOrNull(1)
                ?.text()?.toIntOrNull()
        }
        val foreignId = postClass?.getElementById("foreign_id")?.attr("value")
        val isPositive = postClass?.getElementById("is_positive")?.attr("value")
        val likeUserId = postClass?.selectFirst("input[name=comment-like-user-id]")?.attr("value")
        val commentLikesCount = postClass?.selectFirst("input[name=comment-likes-count]")?.attr("value")
        val commentLikesSum = postClass?.selectFirst("input[name=comment-likes-sum]")?.attr("value")
        val likeCommentStatus = postClass?.selectFirst("input[name=like-comment-status]")?.attr("value")
        val unlikeCommentStatus = postClass?.selectFirst("input[name=unlike-comment-status]")?.attr("value")
        val threadId = replyId ?: basicClass.selectFirst("div[id^=reply-section-wrapper]")
            ?.id()?.substringAfterLast("-")
            ?: postClass?.selectFirst("div[id^=reply-section-wrapper]")
                ?.id()?.substringAfterLast("-")
        val post = VideoComments.VideoComment.POST(
            foreignId.logIfParseNull("commentReply", "foreignId", loginNeeded = true),
            isPositive == "1",
            likeUserId,
            commentLikesCount?.toIntOrNull().logIfParseNull(
                "commentReply", "commentLikesCount", loginNeeded = true
            ),
            commentLikesSum?.toIntOrNull().logIfParseNull(
                "commentReply", "commentLikesSum", loginNeeded = true
            ),
            likeCommentStatus == "1",
            unlikeCommentStatus == "1",
        )
        val reportableId = basicClass.select("span.report-btn").first()?.attr("data-reportable-id")
        val reportableType = basicClass.select("span.report-btn").first()?.attr("data-reportable-type")
        out.add(
            VideoComments.VideoComment(
                avatar = avatarUrl, username = username, date = date,
                content = content,
                thumbUp = thumbUp.logIfParseNull("commentReply", "thumbUp"),
                id = threadId,
                isChildComment = true, post = post, reportableId = reportableId,
                reportableType = reportableType, redirectUrl = ""
            )
        )
    } catch (_: ParseException) {
        Log.d("commentReply", "skip a reply block that does not match the comment markup")
    }
}

internal fun reportCommentResponse(body: String): WebsiteState<String> {
    // 暂时无法判断是否举报成功
    return WebsiteState.Success("已成功檢舉該則評論，我們會儘快處理您的檢舉。")
//        return if (body.contains("已成功檢舉該則評論")) {
//            WebsiteState.Success("已成功檢舉該則評論，我們會儘快處理您的檢舉。")
//        } else {
//            val doc = Jsoup.parse(body)
//            val msg = doc.select("#error").text()
//            if (msg.contains("已成功檢舉")) {
//                WebsiteState.Success(msg)
//            } else {
//                WebsiteState.Error(Throwable("举报失败或未检测到成功提示"))
//            }
//        }
}
