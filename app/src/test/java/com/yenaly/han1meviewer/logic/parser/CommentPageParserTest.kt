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
    fun newReplyMarkupIsParsedIntoChildComments() {
        val state = parseCommentReplies(replyJson(NEW_REPLY_HTML))
        val replies = (state as WebsiteState.Success).info.videoComment

        assertEquals(1, replies.size)
        assertEquals("Carol", replies[0].username)
        assertEquals("a real reply", replies[0].content)
        assertTrue(replies[0].isChildComment)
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
