package com.palmclaw.family.policy

import com.palmclaw.family.model.ActorContext
import com.palmclaw.storage.entities.MessageEntity
import com.palmclaw.storage.entities.SessionEntity

class FamilyScopeDeniedException(val sessionId: String, val actorMemberId: String) :
    Exception("Session $sessionId is not owned by $actorMemberId")

/**
 * Uniform owner check for all repositories touched by a child-facing turn. Legacy sessions with a
 * null owner are unclaimed and never visible to a family member.
 */
class FamilyScopeGuard(private val sessionOwnerLookup: suspend (String) -> String?) {
    suspend fun requireOwned(sessionId: String, actor: ActorContext) {
        val owner = sessionOwnerLookup(sessionId)
        if (owner == null || owner != actor.memberId) {
            throw FamilyScopeDeniedException(sessionId, actor.memberId)
        }
    }

    fun requireOwned(session: SessionEntity, actor: ActorContext) {
        if (session.ownerMemberId == null || session.ownerMemberId != actor.memberId) {
            throw FamilyScopeDeniedException(session.id, actor.memberId)
        }
    }

    fun requireOwned(message: MessageEntity, session: SessionEntity, actor: ActorContext) {
        requireOwned(session, actor)
        val author = message.actorMemberId
        if (author != null && author != actor.memberId) {
            throw FamilyScopeDeniedException(session.id, actor.memberId)
        }
    }
}
