package com.austonstewart.podslots.ui.subs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.austonstewart.podslots.data.db.entity.Subscription
import com.austonstewart.podslots.data.network.FeedFetchException
import com.austonstewart.podslots.data.network.ITunesSearchApi
import com.austonstewart.podslots.data.network.NotPodcastFeedException
import com.austonstewart.podslots.data.repo.SubscriptionCapReachedException
import com.austonstewart.podslots.data.repo.SubscriptionRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

/** Outcome of the add-podcast flow (AD-1/AD-2). */
sealed interface AddOutcome {
    data object Success : AddOutcome
    /** Blocking error dialog with Try again / Dismiss (AD-1). */
    data class UrlError(val message: String) : AddOutcome
    /** Non-blocking message; RSS add still available (AD-2). */
    data class SearchError(val message: String) : AddOutcome
}

class SubsViewModel(private val subscriptionRepository: SubscriptionRepository) : ViewModel() {

    val subscriptions: StateFlow<List<Subscription>> = subscriptionRepository.subscriptions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** AD-2 iTunes search; offline/API failure → non-blocking error. */
    fun search(
        term: String,
        onResults: (List<ITunesSearchApi.SearchResult>) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                val results = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    subscriptionRepository.search(term)
                }
                onResults(results)
            } catch (e: IOException) {
                onError("Search unavailable — check your connection.")
            } catch (e: Exception) {
                onError("Search failed: ${e.message ?: "unknown error"}")
            }
        }
    }

    /** AD-1: add by RSS URL with validation. */
    fun addByUrl(
        rawUrl: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                subscriptionRepository.addByUrl(rawUrl)
                onSuccess()
            } catch (e: SubscriptionCapReachedException) {
                onError(e.message ?: "Subscription limit reached")
            } catch (e: NotPodcastFeedException) {
                onError("This URL isn't a podcast feed with downloadable episodes.")
            } catch (e: FeedFetchException) {
                onError("Couldn't add the feed: ${e.message ?: "unreachable"}")
            } catch (e: IllegalArgumentException) {
                onError(e.message ?: "Invalid URL")
            } catch (e: Exception) {
                onError("Couldn't add the feed: ${e.message ?: "unknown error"}")
            }
        }
    }

    /** AD-2: subscribe from a search result. */
    fun addFromSearch(
        result: ITunesSearchApi.SearchResult,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                subscriptionRepository.addFromSearch(result)
                onSuccess()
            } catch (e: SubscriptionCapReachedException) {
                onError(e.message ?: "Subscription limit reached")
            } catch (e: Exception) {
                onError("Couldn't subscribe: ${e.message ?: "unknown error"}")
            }
        }
    }
}
