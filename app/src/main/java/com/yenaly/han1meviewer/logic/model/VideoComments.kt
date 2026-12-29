package com.yenaly.han1meviewer.logic.model

/**
 * @project Hanime1
 * @author Yenaly Liew
 * @time 2022/06/20 020 21:56
 */
data class VideoComments(
    val videoComment: MutableList<VideoComment>,
    val currentUserId: String? = null,
    val csrfToken: String? = null,
    val nextOffset: Int? = null,
) {
    data class VideoComment(
        // 頭像
        val avatar: String,
        // 作者
        val username: String,
        // 發佈日期
        val date: String,
        // 内容
        val content: String,
        // 點讚數量，登入前不能憑藉post獲取
        var thumbUp: Int? = null,
        // 是否为子评论
        val isChildComment: Boolean,
        // 是否有更多回覆
        val hasMoreReplies: Boolean = false,
        //更多回复数量
        val replyCount: Int? = 0,
        // 評論id，登入前不能憑藉post獲取
        val id: String? = "-1",
        // post 相關
        val post: POST,
        //举报相关
        val redirectUrl: String? = null,
        val reportableId: String? = null,
        val reportableType: String? = null,
        // 分页批次。后加载的批次排在已显示内容之后，避免列表跳动。
        val batch: Int = 0,
    ) {

        /**
         * 打开回复和发表回复都要用评论串 id。
         * reply-section-wrapper 上的 id 才是这条评论；点赞表单里的 foreign_id
         * 在嵌了子回复时可能是另一条评论，拿去 loadReplies 会得到空列表。
         */
        val replyTargetIdOrNull: String?
            get() {
                val threadId = id?.takeIf { it.isNotBlank() && it != "-1" }
                return threadId ?: post.foreignId
            }
        val stableKey get() = replyTargetIdOrNull
            ?: reportableId
            ?: buildString {
                append(username)
                append('|')
                append(date)
                append('|')
                append(content.hashCode())
            }
        val realLikesCount get() = thumbUp
        fun incLikesCount(cancel: Boolean = false): VideoComment {
            return thumbUp?.let {
                copy(
                    thumbUp = it + if (cancel) -1 else 1,
                    post = post.copy(
                        likeCommentStatus = !cancel,
                        unlikeCommentStatus = false
                    )
                )
            } ?: this
        }

        fun decLikesCount(cancel: Boolean = false): VideoComment {
            return thumbUp?.let {
                copy(
                    thumbUp = it - if (cancel) -1 else 1,
                    post = post.copy(
                        likeCommentStatus = false,
                        unlikeCommentStatus = !cancel
                    )
                )
            } ?: this
        }

        data class POST(
            // 對方id
            val foreignId: String? = null,
            // 你點的
            var isPositive: Boolean = false,
            // 你的id
            val likeUserId: String? = null,
            var commentLikesCount: Int? = null,
            var commentLikesSum: Int? = null,
            // 你之前有沒有點過讚
            var likeCommentStatus: Boolean = false,
            // 你之前有沒有點過踩
            var unlikeCommentStatus: Boolean = false,
        )
    }
}

data class PostedComment(
    val comment: VideoComments.VideoComment? = null,
    val commentCount: Int? = null,
)

/**
 * 用於 評論交互 Flow 的返回值
 */
data class VideoCommentArgs(
    // 當前評論所處adapter位置
    val commentPosition: Int,
    // 你當前點擊的是讚還是踩，和comment裏的isPositive不一樣
    val isPositive: Boolean,
    val comment: VideoComments.VideoComment,
)