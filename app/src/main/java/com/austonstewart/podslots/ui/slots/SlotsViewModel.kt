package com.austonstewart.podslots.ui.slots

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.austonstewart.podslots.data.db.dao.QueueEpisode
import com.austonstewart.podslots.data.repo.SlotCard
import com.austonstewart.podslots.data.repo.SlotRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SlotsViewModel(private val slotRepository: SlotRepository) : ViewModel() {

    val slots: StateFlow<List<SlotCard>> = slotRepository.observeSlotCards()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** SL-1: manual drag reorder, persisted. */
    fun reorder(orderedIds: List<Long>) {
        viewModelScope.launch { slotRepository.reorder(orderedIds) }
    }

    /** SL-6 / T3: local refill, no network. */
    fun refill(slotId: Long) {
        viewModelScope.launch { slotRepository.regenerate(slotId) }
    }

    /** SE-4: delete with confirmation handled in UI. */
    fun deleteSlot(slotId: Long) {
        viewModelScope.launch { slotRepository.deleteSlot(slotId) }
    }
}
