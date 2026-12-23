package com.reconvene.data.remote

// Removes a user from everything on the server. Each function can be called again after a failure.
interface AccountRemoteDataSource {
    suspend fun isDeletionStarted(uid: String): Boolean

    // Must come first. It can't be undone, and the rules allow the rest only after it.
    suspend fun startDeletion(uid: String)

    // Ends the user's private chats, takes their name off, and deletes both people's messages in them.
    suspend fun deleteChats(uid: String)

    // Every message the user wrote, also in groups they already left.
    suspend fun deleteMessages(uid: String)

    // Hands each group they host to another member, or disbands it when there's nobody else.
    suspend fun leaveGroups(uid: String)

    // Cancels the pods they host that haven't ended, and takes their name off all pods.
    suspend fun leavePods(uid: String)

    suspend fun deleteBlocks(uid: String)
}
