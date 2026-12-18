package com.austonstewart.podslots.ui.slots

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.austonstewart.podslots.data.db.entity.Subscription
import com.austonstewart.podslots.data.repo.SlotRepository
import com.austonstewart.podslots.data.repo.SubscriptionRepository
import com.austonstewart.podslots.ui.theme.SlotPalette
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Editor state for the Slot form (SE-1). */
data class SlotEditorState(
    val title: String = "",
    val hours: Int = 2,
    val minutes: Int = 0,
    val selectedSourceIds: Set<Long> = emptySet(),
    val searchQuery: String = "",
    val selectedCategory: String? = null,
    val colorIndex: Int = SlotPalette.DEFAULT,
    val isNew: Boolean = true,
    val loaded: Boolean = false,
) {
    val targetDurationSec: Long get() = hours * 3600L + minutes * 60L

    /** SE-1: minutes restricted to 00/15/30/45, hours 1–12, max 12 h 45 m. */
    val minutesOptions: List<Int> = listOf(0, 15, 30, 45)

    fun withMaxEnforced(): SlotEditorState = when {
        hours > 12 -> copy(hours = 12, minutes = 45.coerceAtMost(minutes))
        hours == 12 && minutes > 45 -> copy(minutes = 45)
        else -> this
    }
}

data class SlotEditorUiData(
    val state: SlotEditorState = SlotEditorState(),
    val subscriptions: List<Subscription> = emptyList(),
    val categories: List<String> = emptyList(),
)

class SlotEditorViewModel(
    private val slotRepository: SlotRepository,
    subscriptionRepository: SubscriptionRepository,
    private val slotId: Long?, // null = create
) : ViewModel() {

    private val state = MutableStateFlow(SlotEditorState(isNew = slotId == null))

    val uiData: StateFlow<SlotEditorUiData> = combine(
        state,
        subscriptionRepository.subscriptions,
    ) { editorState, subs ->
        val categories = subs.mapNotNull { it.category }.distinct().sorted()
        val visible = when {
            editorState.selectedCategory != null -> subs.filter { it.category == editorState.selectedCategory }
            editorState.searchQuery.isNotBlank() -> subs.filter {
                it.title.contains(editorState.searchQuery, ignoreCase = true) ||
                    it.author.contains(editorState.searchQuery, ignoreCase = true) ||
                    it.description.contains(editorState.searchQuery, ignoreCase = true)
            }
            else -> subs
        }
        SlotEditorUiData(editorState, visible, categories)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SlotEditorUiData())

    init {
        if (slotId != null) {
            viewModelScope.launch {
                val slot = slotRepository.getSlot(slotId) ?: return@launch
                val sourceIds = slotRepository.getSourceIds(slotId)
                state.value = SlotEditorState(
                    title = slot.title,
                    hours = (slot.targetDurationSec / 3600).toInt(),
                    minutes = ((slot.targetDurationSec % 3600) / 60).toInt(),
                    selectedSourceIds = sourceIds.toSet(),
                    colorIndex = slot.colorIndex,
                    isNew = false,
                    loaded = true,
                )
            }
        } else {
            state.value = state.value.copy(loaded = true)
        }
    }

    fun setTitle(title: String) {
        state.value = state.value.copy(title = title.take(50)) // SE-1: 50-char limit
    }

    fun setHours(hours: Int) {
        state.value = state.value.copy(hours = hours.coerceIn(1, 12)).withMaxEnforced()
    }

    fun setMinutes(minutes: Int) {
        state.value = state.value.copy(minutes = minutes).withMaxEnforced()
    }

    fun toggleSource(subscriptionId: Long) {
        val current = state.value.selectedSourceIds
        state.value = state.value.copy(
            selectedSourceIds = if (subscriptionId in current) {
                current - subscriptionId
            } else {
                current + subscriptionId
            },
        )
    }

    fun setSearchQuery(query: String) {
        state.value = state.value.copy(searchQuery = query)
    }

    fun selectCategory(category: String?) {
        state.value = state.value.copy(selectedCategory = category)
    }

    fun setColor(index: Int) {
        state.value = state.value.copy(colorIndex = index)
    }

    /** SE-2 (create, T6) / SE-3 (edit, T5). */
    fun save(onSaved: (Long) -> Unit) {
        val s = state.value
        viewModelScope.launch {
            val id = if (s.isNew) {
                slotRepository.createSlot(
                    s.title.ifBlank { "New Slot" },
                    s.targetDurationSec,
                    s.selectedSourceIds.toList(),
                    s.colorIndex,
                )
            } else {
                slotRepository.updateSlot(
                    slotId!!,
                    s.title.ifBlank { "New Slot" },
                    s.targetDurationSec,
                    s.selectedSourceIds.toList(),
                    s.colorIndex,
                )
                slotId
            }
            onSaved(id)
        }
    }

    /** SE-4: delete with UI confirmation. */
    fun delete(onDeleted: () -> Unit) {
        if (slotId == null) return
        viewModelScope.launch {
            slotRepository.deleteSlot(slotId)
            onDeleted()
        }
    }
}
