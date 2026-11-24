package app.grams.telegram

/** A missing message is an idempotent success; permission and age errors must reach the user. */
suspend fun TelegramApi.deleteDocumentMessages(chatId: Long, messageIds: List<Long>) {
    for (id in messageIds.distinct()) {
        try {
            check(deleteMessage(chatId, id)) { "Telegram did not confirm deletion" }
        } catch (e: TelegramApiException) {
            if (e.code != 400 || !e.description.contains("message to delete not found", ignoreCase = true)) throw e
        }
    }
}
