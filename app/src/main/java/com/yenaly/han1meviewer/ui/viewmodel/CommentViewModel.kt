package com.yenaly.han1meviewer.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import com.yenaly.han1meviewer.Preferences
import com.yenaly.han1meviewer.R
import com.yenaly.han1meviewer.logic.NetworkRepo
import com.yenaly.han1meviewer.logic.model.CommentPlace
import com.yenaly.han1meviewer.logic.model.PostedComment
import com.yenaly.han1meviewer.logic.model.ReportReason
import com.yenaly.han1meviewer.logic.model.VideoCommentArgs
import com.yenaly.han1meviewer.logic.model.VideoComments
import com.yenaly.han1meviewer.logic.state.WebsiteState
import com.yenaly.han1meviewer.ui.screen.video.CommentSortType
import com.yenaly.han1meviewer.ui.screen.video.MoreCommentsState
import com.yenaly.han1meviewer.ui.viewmodel.AppViewModel.csrfToken
import com.yenaly.han1meviewer.util.loadAssetAs
import com.yenaly.yenaly_libs.base.YenalyViewModel
import com.yenaly.yenaly_libs.utils.showShortToast
import com.yenaly.yenaly_libs.utils.unsafeLazy
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * @project Han1meViewer
 * @author Yenaly Liew
 * @time 2022/06/28 028 14:18
 */
class CommentViewModel(application: Application) : YenalyViewModel(application) {

    data class CommentUiState(
        val firstVisibleItemIndex: Int = 0,
        val firstVisibleItemScrollOffset: Int = 0,
        val childCommentId: String? = null,
    )

    lateinit var code: String

    private val commentUiStateMap = mutableMapOf<String, CommentUiState>()

    var currentUserId: String? = null
        get() = field?.takeIf { it.isNotBlank() }
            ?: Preferences.savedUserId.takeIf { Preferences.isAlreadyLogin && it.isNotBlank() }
    //reportMessage为点击举报按钮之后的响应及错误信息
    private val _reportMessage = MutableSharedFlow<Message>()
    val reportMessage = _reportMessage.asSharedFlow()
    data class Message(
        @param:StringRes val resId: Int,
        val args: List<Any> = emptyList()
    )

    private val _videoCommentStateFlow =
        MutableStateFlow<WebsiteState<VideoComments>>(WebsiteState.Loading)
    val videoCommentStateFlow = _videoCommentStateFlow.asStateFlow()

    private val _videoReplyStateFlow =
        MutableStateFlow<WebsiteState<VideoComments>>(WebsiteState.Loading)
    val videoReplyStateFlow = _videoReplyStateFlow.asStateFlow()

    private val _videoCommentFlow = MutableStateFlow(emptyList<VideoComments.VideoComment>())
    val videoCommentFlow = _videoCommentFlow.asStateFlow()

    private val _videoReplyFlow = MutableStateFlow(emptyList<VideoComments.VideoComment>())
    val videoReplyFlow = _videoReplyFlow.asStateFlow()
    private var commentJob: Job? = null
    private var commentRequestKey: Pair<String, String>? = null
    private var replyJob: Job? = null
    private var replyRequestId: String? = null

    private val _postCommentFlow =
        MutableSharedFlow<WebsiteState<PostedComment>>(replay = 0)
    val postCommentFlow = _postCommentFlow.asSharedFlow()

    private val _postReplyFlow =
        MutableSharedFlow<WebsiteState<Unit>>(replay = 0)
    val postReplyFlow = _postReplyFlow.asSharedFlow()

    private val _commentLikeFlow =
        MutableSharedFlow<WebsiteState<VideoCommentArgs>>(replay = 0)
    val commentLikeFlow = _commentLikeFlow.asSharedFlow()
    val reportReason by unsafeLazy {
        loadAssetAs<List<ReportReason>>("report_reason.json").orEmpty()
    }

    private val _currentSortType = MutableStateFlow(CommentSortType.LATEST)
    val currentSortType = _currentSortType.asStateFlow()
    fun setSortType(type: CommentSortType) {
        _currentSortType.value = type
        // 主动切换排序时，已加载的各批评论一起重新排序。
        _videoCommentFlow.update { list -> list.map { if (it.batch != 0) it.copy(batch = 0) else it } }
    }

    fun getCommentUiState(code: String): CommentUiState {
        return commentUiStateMap[code] ?: CommentUiState()
    }

    fun setCommentScrollState(
        code: String,
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
    ) {
        val current = commentUiStateMap[code] ?: CommentUiState()
        commentUiStateMap[code] = current.copy(
            firstVisibleItemIndex = firstVisibleItemIndex,
            firstVisibleItemScrollOffset = firstVisibleItemScrollOffset,
        )
    }

    fun setChildCommentId(code: String, childCommentId: String?) {
        val current = commentUiStateMap[code] ?: CommentUiState()
        commentUiStateMap[code] = current.copy(childCommentId = childCommentId)
    }

    fun clearCommentData(){
        _videoCommentFlow.value = emptyList()
    }
    private var moreCommentsJob: Job? = null
    private var nextCommentOffset: Int? = null
    private val _moreCommentsState = MutableStateFlow(MoreCommentsState.Idle)
    val moreCommentsState = _moreCommentsState.asStateFlow()

    fun loadMoreComments() {
        val requestKey = commentRequestKey ?: return
        val offset = nextCommentOffset ?: return
        if (moreCommentsJob?.isActive == true || commentJob?.isActive == true) return
        _moreCommentsState.value = MoreCommentsState.Loading
        moreCommentsJob = viewModelScope.launch {
            var failed = false
            NetworkRepo.getMoreComments(requestKey.first, requestKey.second, offset)
                .collect { state ->
                    if (commentRequestKey != requestKey) return@collect
                    when (state) {
                        is WebsiteState.Success -> {
                            val page = state.info
                            val prevList = _videoCommentFlow.value
                            val known = prevList.mapTo(HashSet()) { it.stableKey }
                            val added = page.videoComment
                                .filter { it.stableKey !in known }
                                .map { it.copy(batch = offset) }
                            nextCommentOffset = page.nextOffset?.takeIf {
                                it > offset && added.isNotEmpty()
                            }
                            if (added.isNotEmpty()) _videoCommentFlow.value = prevList + added
                        }
                        is WebsiteState.Error -> failed = true
                        WebsiteState.Loading -> Unit
                    }
                }
            _moreCommentsState.value = if (failed) MoreCommentsState.Failed else MoreCommentsState.Idle
        }
    }

    fun getComment(type: String, code: String) {
        val requestKey = type to code
        commentJob?.cancel()
        moreCommentsJob?.cancel()
        _moreCommentsState.value = MoreCommentsState.Idle
        nextCommentOffset = null
        commentRequestKey = requestKey
        commentJob = viewModelScope.launch {
            _videoCommentStateFlow.value = WebsiteState.Loading
            NetworkRepo.getComments(type, code).collect { state ->
                if (commentRequestKey != requestKey) return@collect
                if (state is WebsiteState.Success) nextCommentOffset = state.info.nextOffset
                _videoCommentStateFlow.value = state
                _videoCommentFlow.update { prevList ->
                    when (state) {
                        is WebsiteState.Success -> state.info.videoComment
                        is WebsiteState.Loading -> emptyList()
                        else -> prevList
                    }
                }
            }
        }
    }

    fun updateComments(comments: List<VideoComments.VideoComment>) {
        _videoCommentFlow.update { comments }
    }

    fun getCommentReply(commentId: String) {
        replyJob?.cancel()
        replyRequestId = commentId
        replyJob = viewModelScope.launch {
            // 每次获取评论回复时，都会重新加载。上一次请求的结果不能写进这次打开的列表。
            _videoReplyStateFlow.value = WebsiteState.Loading
            _videoReplyFlow.value = emptyList()
            NetworkRepo.getCommentReply(commentId).collect { state ->
                if (replyRequestId != commentId) return@collect
                _videoReplyStateFlow.value = state
                _videoReplyFlow.update { prevList ->
                    when (state) {
                        is WebsiteState.Success -> state.info.videoComment
                        is WebsiteState.Loading -> emptyList()
                        else -> prevList
                    }
                }
            }
        }
    }

    fun postComment(
        currentUserId: String,
        targetUserId: String,
        type: String,
        text: String,
    ) {
        viewModelScope.launch {
            NetworkRepo.postComment(csrfToken, currentUserId, targetUserId, type, text)
                .collect { state ->
                    when (state) {
                        is WebsiteState.Success -> {
                            showShortToast(R.string.send_success)
                            if (commentRequestKey == (type to targetUserId)) {
                                val posted = state.info.comment
                                if (posted == null) {
                                    getComment(type, targetUserId)
                                } else {
                                    // 评论分批加载后，新评论不一定出现在第一批，直接插入当前列表。
                                    _videoCommentFlow.update { prev ->
                                        listOf(posted.copy(batch = -1)) +
                                            prev.filter { it.stableKey != posted.stableKey }
                                    }
                                }
                            }
                            _postCommentFlow.emit(state)
                        }
                        is WebsiteState.Error -> {
                            val message = state.throwable.message
                            if (message.isNullOrBlank()) showShortToast(R.string.send_failed) else showShortToast(message)
                            _postCommentFlow.emit(state)
                        }
                        WebsiteState.Loading -> _postCommentFlow.emit(WebsiteState.Loading)
                    }
                }
        }
    }

    fun postReply(
        replyCommentId: String,
        text: String,
    ) {
        viewModelScope.launch {
            NetworkRepo.postCommentReply(csrfToken, replyCommentId, text)
                .collect { state ->
                    // 子回复面板打开时由面板自己提示并刷新。
                    val sheetOpen = replyRequestId == replyCommentId
                    when (state) {
                        is WebsiteState.Success -> {
                            if (!sheetOpen) showShortToast(R.string.send_success)
                            _videoCommentFlow.update { prev ->
                                prev.map { comment ->
                                    if (comment.replyTargetIdOrNull == replyCommentId) {
                                        comment.copy(
                                            hasMoreReplies = true,
                                            replyCount = (comment.replyCount ?: 0) + 1,
                                        )
                                    } else comment
                                }
                            }
                        }
                        is WebsiteState.Error -> if (!sheetOpen) showShortToast(R.string.send_failed)
                        WebsiteState.Loading -> Unit
                    }
                    _postReplyFlow.emit(state)
                }
        }
    }

    fun likeComment(
        isPositive: Boolean, commentPosition: Int,
        comment: VideoComments.VideoComment, likeCommentStatus: Boolean = false,
        unlikeCommentStatus: Boolean = false,
    ) = likeCommentInternal(
        CommentPlace.COMMENT, isPositive, commentPosition,
        comment, likeCommentStatus, unlikeCommentStatus
    )

    fun likeChildComment(
        isPositive: Boolean, commentPosition: Int,
        comment: VideoComments.VideoComment, likeCommentStatus: Boolean = false,
        unlikeCommentStatus: Boolean = false,
    ) = likeCommentInternal(
        CommentPlace.CHILD_COMMENT, isPositive, commentPosition,
        comment, likeCommentStatus, unlikeCommentStatus
    )

    private fun likeCommentInternal(
        commentPlace: CommentPlace,
        isPositive: Boolean,
        commentPosition: Int,
        comment: VideoComments.VideoComment,
        likeCommentStatus: Boolean = false,
        unlikeCommentStatus: Boolean = false,
    ) {
        viewModelScope.launch {
            NetworkRepo.likeComment(
                csrfToken,
                commentPlace,
                comment.post.foreignId,
                isPositive,
                comment.post.likeUserId,
                comment.post.commentLikesCount ?: 0,
                comment.post.commentLikesSum ?: 0,
                likeCommentStatus,
                unlikeCommentStatus,
                commentPosition, comment
            ).collect { argState ->
                _commentLikeFlow.emit(argState)
                if (argState is WebsiteState.Success) {
                    when (commentPlace) {
                        CommentPlace.COMMENT -> _videoCommentFlow.update { prevList ->
                            prevList.map { item ->
                                if (isSameComment(item, comment)) {
                                    item.handleCommentLike(argState.info)
                                } else {
                                    item
                                }
                            }
                        }

                        CommentPlace.CHILD_COMMENT -> _videoReplyFlow.update { prevList ->
                            prevList.map { item ->
                                if (isSameComment(item, comment)) {
                                    item.handleCommentLike(argState.info)
                                } else {
                                    item
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun isSameComment(
        a: VideoComments.VideoComment,
        b: VideoComments.VideoComment,
    ): Boolean {
        if (!a.reportableId.isNullOrBlank() && !b.reportableId.isNullOrBlank()) {
            return a.reportableId == b.reportableId
        }
        val aTarget = a.replyTargetIdOrNull
        val bTarget = b.replyTargetIdOrNull
        if (!aTarget.isNullOrBlank() && !bTarget.isNullOrBlank()) {
            return aTarget == bTarget
        }
        return a.stableKey == b.stableKey
    }

    private fun VideoComments.VideoComment.handleCommentLike(
        args: VideoCommentArgs,
    ) = if (args.isPositive) {
        this.incLikesCount(cancel = post.likeCommentStatus)
    } else {
        this.decLikesCount(cancel = post.unlikeCommentStatus)
    }

    fun handleCommentLike(args: VideoCommentArgs) {
        if (args.isPositive) {
            if (args.comment.post.likeCommentStatus) {
                showShortToast(R.string.cancel_thumb_up_success)
            } else {
                showShortToast(R.string.thumb_up_success)
            }
        } else {
            if (args.comment.post.unlikeCommentStatus) {
                showShortToast(R.string.cancel_thumb_down_success)
            } else {
                showShortToast(R.string.thumb_down_success)
            }
        }
    }

    fun reportComment(
        reason: String,
        currentUserId: String?,
        redirectUrl: String,
        reportableType: String?,
        reportableId: String?
    ){
        viewModelScope.launch {
            Log.i("ReportComment", "csrfToken:${csrfToken}")
            NetworkRepo.reportComment(
                csrfToken = csrfToken,
                reason = reason,
                currentUserId = currentUserId,
                redirectUrl = redirectUrl,
                reportableType = reportableType,
                reportableId = reportableId
            ).collect { state ->
                when(state){
                    is WebsiteState.Error -> {
                        _reportMessage.emit(
                            Message(
                                R.string.report_failed,
                                listOf(state.throwable.message ?: "unknown")
                            )
                        )
                    }
                    WebsiteState.Loading -> {

                    }
                    is WebsiteState.Success<*> -> {
                        _reportMessage.emit(Message(R.string.report_success))
                    }
                }
            }
        }
    }
    fun clearVideoReplyList() {
        replyJob?.cancel()
        replyRequestId = null
        _videoReplyFlow.value = emptyList()
    }
}
