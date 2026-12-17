package com.polar.pulsecoach.ui.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.coach.CoachAgent
import com.polar.pulsecoach.coach.CoachContext
import com.polar.pulsecoach.coach.CoachFormat
import com.polar.pulsecoach.coach.CoachReply
import com.polar.pulsecoach.coach.CoachResponder
import com.polar.pulsecoach.coach.CoachState
import com.polar.pulsecoach.coach.QuickPrompt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

data class ChatMessage(val id: Long, val fromUser: Boolean, val text: String, val evidence: String? = null)

enum class CoachMode { LOADING, NO_CONSENT, READY }

data class CoachUiState(
    val mode: CoachMode = CoachMode.LOADING,
    /** "Coach can see" chips: what data the rules have. */
    val canSee: List<String> = emptyList(),
    val messages: List<ChatMessage> = emptyList(),
    val prompts: List<QuickPrompt> = CoachResponder.quickPrompts,
    val draft: String = ""
)

/** Coach tab: the agent's insights as the chat opening, then questions answered from templates. */
@HiltViewModel
class CoachViewModel @Inject constructor(agent: CoachAgent) : ViewModel() {

    private val coach = agent.state.stateIn(viewModelScope, SharingStarted.Eagerly, CoachState.Loading)
    /** Chat history, in memory only. */
    private val chat = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val draft = MutableStateFlow("")
    private var nextId = 0L

    init {
        viewModelScope.launch {
            coach.collect { s ->
                when (s) {
                    is CoachState.Ready -> if (chat.value.isEmpty()) chat.value = opening(s)
                    // Consent withdrawn or signed out: forget everything said about the data.
                    CoachState.NoConsent, CoachState.SignedOut -> chat.value = emptyList()
                    CoachState.Loading -> Unit
                }
            }
        }
    }

    val state: StateFlow<CoachUiState> = combine(coach, chat, draft) { s, messages, d ->
        when (s) {
            is CoachState.Ready -> CoachUiState(CoachMode.READY, canSee(s.context), messages, draft = d)
            CoachState.NoConsent -> CoachUiState(CoachMode.NO_CONSENT)
            else -> CoachUiState(CoachMode.LOADING)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CoachUiState())

    fun onDraft(text: String) { draft.value = text }

    fun send() {
        val q = draft.value.trim()
        if (q.isEmpty()) return
        val s = coach.value as? CoachState.Ready ?: return
        draft.value = ""
        add(q, CoachResponder.reply(q, fresh(s), s.insights))
    }

    fun ask(prompt: QuickPrompt) {
        val s = coach.value as? CoachState.Ready ?: return
        add(prompt.label, CoachResponder.answer(prompt.intent, fresh(s), s.insights))
    }

    /** "+" in the header: clears the chat and starts again from the current insights. */
    fun newChat() {
        val s = coach.value as? CoachState.Ready
        chat.value = if (s == null) emptyList() else opening(s)
    }

    private fun add(question: String, reply: CoachReply) = chat.update {
        it + ChatMessage(nextId++, true, question) + ChatMessage(nextId++, false, reply.text, reply.evidence)
    }

    private fun opening(s: CoachState.Ready) =
        CoachResponder.opening(fresh(s), s.insights, LocalTime.now().hour).map { ChatMessage(nextId++, false, it.text, it.evidence) }

    private fun fresh(s: CoachState.Ready): CoachContext = s.context.copy(now = System.currentTimeMillis())

    companion object {
        fun canSee(ctx: CoachContext): List<String> = listOfNotNull(
            CoachFormat.count(ctx.weights.size, "weigh-in"),
            ctx.measurements.size.takeIf { it > 0 }?.let { CoachFormat.count(it, "measurement") },
            ctx.checkIns.size.takeIf { it > 0 }?.let { CoachFormat.count(it, "photo check-in") },
            CoachFormat.count(ctx.goals.size, "goal"),
            "Profile",
            if (ctx.restingHr == null) null else "Heart rate"
        )
    }
}
