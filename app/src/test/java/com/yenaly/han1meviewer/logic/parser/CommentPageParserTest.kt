package com.yenaly.han1meviewer.logic.parser

import com.yenaly.han1meviewer.logic.state.WebsiteState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentPageParserTest {

    @Test
    fun newCommentBlocksStaySeparateAndKeepTheirOwnReplyTarget() {
        val state = parseComments(commentJson(NEW_COMMENT_HTML))
        val comments = (state as WebsiteState.Success).info.videoComment

        assertEquals(2, comments.size)

        val first = comments[0]
        assertEquals("Alice", first.username)
        assertEquals("first comment", first.content)
        assertEquals("1001", first.id)
        assertFalse(first.hasMoreReplies)

        val second = comments[1]
        assertEquals("Bob", second.username)
        assertEquals("second comment", second.content)
        assertEquals("1002", second.id)
        assertTrue(second.hasMoreReplies)
        assertEquals(1, second.replyCount)
        assertEquals("1002", second.replyTargetIdOrNull)
    }

    @Test
    fun oldFourNodeCommentsKeepTheirOwnReplyTarget() {
        val state = parseComments(commentJson(OLD_COMMENT_HTML))
        val comments = (state as WebsiteState.Success).info.videoComment

        assertEquals(2, comments.size)

        val first = comments[0]
        assertEquals("Alice", first.username)
        assertEquals("first comment", first.content)
        assertEquals("3001", first.id)
        assertTrue(first.hasMoreReplies)
        assertEquals(2, first.replyCount)
        assertEquals("3001", first.replyTargetIdOrNull)

        val second = comments[1]
        assertEquals("Bob", second.username)
        assertEquals("second comment", second.content)
        assertEquals("3002", second.id)
        assertFalse(second.hasMoreReplies)
        assertEquals("3002", second.replyTargetIdOrNull)
    }

    @Test
    fun nestedReplyButtonDoesNotStealTheParentCommentId() {
        val state = parseComments(commentJson(NESTED_REPLY_HTML))
        val comments = (state as WebsiteState.Success).info.videoComment

        assertEquals(1, comments.size)
        assertEquals("Alice", comments[0].username)
        assertEquals("4001", comments[0].id)
        assertEquals("4001", comments[0].replyTargetIdOrNull)
        assertTrue(comments[0].hasMoreReplies)
        assertEquals(1, comments[0].replyCount)
    }

    @Test
    fun newReplyMarkupIsParsedIntoChildComments() {
        val state = parseCommentReplies(replyJson(NEW_REPLY_HTML))
        val replies = (state as WebsiteState.Success).info.videoComment

        assertEquals(1, replies.size)
        assertEquals("Carol", replies[0].username)
        assertEquals("a real reply", replies[0].content)
        assertTrue(replies[0].isChildComment)
    }

    @Test
    fun replyBlocksKeepTheirOwnIdAndLikeCount() {
        fun reply(id: String, likes: Int) = """
<div data-reply-id="$id">
  <div class="report-btn-wrapper">
    <a href="https://example.com/user/3"><img src="https://example.com/c.jpg"></a>
    <div class="comment-index-text"><a href="https://example.com/user/3">Carol</a><span style="color:gray">2週前</span></div>
    <div class="comment-index-text"><span class="notif-highlight-text">reply $id</span></div>
  </div>
  <div><div>
    <span style="color:white" class="material-icons-outlined">thumb_up</span>
    <span style="color:gray">$likes</span>
    <input id="foreign_id" value="$id">
    <input name="comment-likes-count" value="$likes">
    <input name="comment-likes-sum" value="$likes">
  </div></div>
</div>
"""
        val html = """<div id="reply-start-1002">${reply("2001", 4)}${reply("2002", 7)}</div>"""
        val replies = (parseCommentReplies(replyJson(html)) as WebsiteState.Success).info.videoComment

        assertEquals(listOf("2001", "2002"), replies.map { it.id })
        assertEquals(listOf(4, 7), replies.map { it.thumbUp })
    }

    @Test
    fun commentPaginationIsReadFromSentinelAndNextPage() {
        val html = NEW_COMMENT_HTML +
            """<div id="comment-scroll-sentinel" data-next-offset="100" data-has-more="1"></div>"""
        val first = (parseComments(commentJson(html)) as WebsiteState.Success).info
        assertEquals(100, first.nextOffset)

        val block = org.jsoup.Jsoup.parse(NEW_COMMENT_HTML)
            .selectFirst(".comment-item-block")!!.outerHtml()
        val page = (parseCommentsPage(
            """{"items_html":${quote(block)},"has_more":true,"next_offset":200}"""
        ) as WebsiteState.Success).info
        assertEquals("1001", page.videoComment.single().id)
        assertEquals(200, page.nextOffset)

        val last = (parseCommentsPage(
            """{"items_html":${quote(block)},"has_more":false,"next_offset":null}"""
        ) as WebsiteState.Success).info
        assertEquals(null, last.nextOffset)
    }

    @Test
    fun postedCommentIsReadFromResponse() {
        val block = org.jsoup.Jsoup.parse(NEW_COMMENT_HTML)
            .selectFirst(".comment-item-block")!!.outerHtml()
        val posted = parsePostedComment("""{"single_video_comment":${quote(block)},"comment_count":12}""")
        assertEquals("1001", posted.comment?.id)
        assertEquals(12, posted.commentCount)
        assertEquals(null, parsePostedComment("not json").comment)
    }

    private fun commentJson(html: String): String =
        """{"comments":${quote(html)}}"""

    private fun replyJson(html: String): String =
        """{"comment_id":"1002","replies":${quote(html)}}"""

    private fun quote(value: String): String =
        buildString {
            append('"')
            value.forEach { ch ->
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
            append('"')
        }

    private companion object {
        const val NEW_COMMENT_HTML = """
<div id="comment-start">
  <div class="comment-item-block" data-comment-id="1001">
    <a href="https://example.com/user/1"><img src="https://example.com/a.jpg"></a>
    <div class="report-btn-wrapper">
      <div class="comment-index-text"><a href="https://example.com/user/1">Alice</a><span>1天前</span></div>
      <div class="comment-index-text">first comment</div>
      <span class="report-btn" data-reportable-id="1001" data-reportable-type="comment">more_vert</span>
    </div>
    <div id="comment-like-form-wrapper">
      <span style="color:white">thumb_up</span>
      <span style="color:gray">3</span>
      <input id="foreign_id" value="1001">
      <input id="is_positive" value="1">
      <input name="comment-like-user-id" value="9">
      <input name="comment-likes-count" value="3">
      <input name="comment-likes-sum" value="3">
      <input name="like-comment-status" value="0">
      <input name="unlike-comment-status" value="0">
    </div>
    <div id="reply-section-wrapper-1001" class="reply-section-wrapper"></div>
  </div>
  <br>
  <div class="comment-item-block" data-comment-id="1002">
    <a href="https://example.com/user/2"><img src="https://example.com/b.jpg"></a>
    <div class="report-btn-wrapper">
      <div class="comment-index-text"><a href="https://example.com/user/2">Bob</a><span>1天前</span></div>
      <div class="comment-index-text">second comment</div>
      <span class="report-btn" data-reportable-id="1002" data-reportable-type="comment">more_vert</span>
    </div>
    <div id="comment-like-form-wrapper">
      <span style="color:white">thumb_up</span>
      <span style="color:gray">2</span>
      <div class="load-replies-btn" data-commentid="1002">查看 1 则回复</div>
      <input id="foreign_id" value="1002">
      <input id="is_positive" value="1">
      <input name="comment-like-user-id" value="9">
      <input name="comment-likes-count" value="2">
      <input name="comment-likes-sum" value="2">
      <input name="like-comment-status" value="0">
      <input name="unlike-comment-status" value="0">
    </div>
    <div id="reply-section-wrapper-1002" class="reply-section-wrapper"></div>
  </div>
</div>
"""

        const val OLD_COMMENT_HTML = """
<div id="comment-start">
  <div><img src="https://example.com/a.jpg"></div>
  <div>
    <div class="comment-index-text"><a href="https://example.com/user/1">Alice</a><span>1天前</span></div>
    <div class="comment-index-text">first comment</div>
  </div>
  <div id="comment-like-form-wrapper">
    <span style="color:white">thumb_up</span>
    <span style="color:gray">3</span>
    <input id="foreign_id" value="3001">
    <input id="is_positive" value="1">
    <input name="comment-like-user-id" value="9">
    <input name="comment-likes-count" value="3">
    <input name="comment-likes-sum" value="3">
    <input name="like-comment-status" value="0">
    <input name="unlike-comment-status" value="0">
  </div>
  <div></div>
  <div id="reply-section-wrapper-3001" class="reply-section-wrapper">
    <div class="load-replies-btn" data-commentid="3001">查看 2 则回复</div>
  </div>
  <div><img src="https://example.com/b.jpg"></div>
  <div>
    <div class="comment-index-text"><a href="https://example.com/user/2">Bob</a><span>1天前</span></div>
    <div class="comment-index-text">second comment</div>
  </div>
  <div id="comment-like-form-wrapper">
    <span style="color:white">thumb_up</span>
    <span style="color:gray">1</span>
    <input id="foreign_id" value="3002">
    <input id="is_positive" value="1">
    <input name="comment-like-user-id" value="9">
    <input name="comment-likes-count" value="1">
    <input name="comment-likes-sum" value="1">
    <input name="like-comment-status" value="0">
    <input name="unlike-comment-status" value="0">
  </div>
  <div></div>
  <div id="reply-section-wrapper-3002" class="reply-section-wrapper"></div>
</div>
"""

        const val NESTED_REPLY_HTML = """
<div id="comment-start">
  <div class="comment-item-block">
    <a href="https://example.com/user/1"><img src="https://example.com/a.jpg"></a>
    <div class="report-btn-wrapper">
      <div class="comment-index-text"><a href="https://example.com/user/1">Alice</a><span>1天前</span></div>
      <div class="comment-index-text">parent comment</div>
      <span class="report-btn" data-reportable-id="4001" data-reportable-type="comment">more_vert</span>
    </div>
    <div id="comment-like-form-wrapper">
      <span style="color:white">thumb_up</span>
      <span style="color:gray">3</span>
      <input id="foreign_id" value="4001">
      <input id="is_positive" value="1">
      <input name="comment-like-user-id" value="9">
      <input name="comment-likes-count" value="3">
      <input name="comment-likes-sum" value="3">
      <input name="like-comment-status" value="0">
      <input name="unlike-comment-status" value="0">
    </div>
    <div id="reply-section-wrapper-4001" class="reply-section-wrapper">
      <div class="comment-item-block">
        <img src="https://example.com/c.jpg">
        <div class="comment-index-text"><a href="https://example.com/user/3">Carol</a><span>1天前</span></div>
        <div class="comment-index-text">nested reply</div>
        <div class="load-replies-btn" data-commentid="4999">查看 3 则回复</div>
        <div id="reply-section-wrapper-4999" class="reply-section-wrapper"></div>
      </div>
      <div class="load-replies-btn" data-commentid="4001">查看 1 则回复</div>
    </div>
  </div>
</div>
"""

        const val NEW_REPLY_HTML = """
<div id="reply-start-1002" style="margin-top: -8px;">
  <div data-reply-id="2001">
    <div class="report-btn-wrapper">
      <a href="https://example.com/user/3"><img src="https://example.com/c.jpg"></a>
      <div class="comment-index-text"><a href="https://example.com/user/3">Carol</a><span>1天前</span></div>
      <div class="comment-index-text">a real reply</div>
      <span class="report-btn" data-reportable-id="2001" data-reportable-type="reply">more_vert</span>
    </div>
    <div>
      <span style="color:white">thumb_up</span>
      <span style="color:gray">0</span>
      <input id="foreign_id" value="2001">
      <input id="is_positive" value="1">
      <input name="comment-like-user-id" value="9">
      <input name="comment-likes-count" value="0">
      <input name="comment-likes-sum" value="0">
      <input name="like-comment-status" value="0">
      <input name="unlike-comment-status" value="0">
    </div>
  </div>
</div>
"""
    }
}
