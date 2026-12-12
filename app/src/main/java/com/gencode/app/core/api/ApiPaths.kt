package com.gencode.app.core.api

/** GenCode API yolları. Kumanda da bu sabitleri kullanır; yol değişirse tek yerden değişir. */
object ApiPaths {
    const val SESSIONS = "/api/sessions"
    const val EVENTS = "/api/events"

    const val MODELS = "/api/models"
    const val MODELS_ORDER = "$MODELS/order"
    const val MODELS_ACTIVE = "$MODELS/active"

    const val FILES = "/api/files"
    const val FILES_SEARCH = "/api/files/search"
    const val FILES_DOWNLOAD = "$FILES/download"
    const val FILES_UPLOAD = "$FILES/upload"
    const val FILES_MOVE = "$FILES/move"
    const val FILES_COPY = "$FILES/copy"
    const val FILES_RENAME = "$FILES/rename"
    const val FILES_MKDIR = "$FILES/mkdir"
    const val FILES_TRASH_ITEM = "$FILES/trash"
    const val FILES_TRASH_EMPTY = "$FILES/trash/empty"

    const val POWER = "/api/power"
    const val POWER_STOP = "$POWER/stop"
    const val POWER_START = "$POWER/start"
    const val POWER_RESTART = "$POWER/restart"

    const val GIT = "/api/git"
    const val GIT_STATUS = "$GIT/status"
    const val GIT_BRANCHES = "$GIT/branches"
    const val GIT_DIFF = "$GIT/diff"
    const val GIT_COMMIT = "$GIT/commit"
    const val GIT_PUSH = "$GIT/push"
    const val GIT_PULL = "$GIT/pull"
    const val GIT_CHECKOUT = "$GIT/checkout"

    const val TERMINALS = "/api/terminals"

    const val TEAM = "/api/team"
    const val TEAM_START = "$TEAM/start"
    const val TEAM_STOP = "$TEAM/stop"

    const val JOBS = "/api/jobs"

    const val USAGE_SUMMARY = "/api/usage/summary"
    const val HEALTH_CHECKS = "/api/health/checks"
    const val HEALTH_GIT_IDENTITY = "/api/health/git-identity"
    const val HEALTH_INSTALL_GIT = "/api/health/install-git"

    const val PROVIDERS = "/api/providers"
    const val CREDENTIALS = "/api/credentials"

    fun prompt(sessionId: String) = "$SESSIONS/$sessionId/prompt"
    fun abort(sessionId: String) = "$SESSIONS/$sessionId/abort"
    fun messages(sessionId: String) = "$SESSIONS/$sessionId/messages"
    fun diff(sessionId: String) = "$SESSIONS/$sessionId/diff"
    fun usage(sessionId: String) = "$SESSIONS/$sessionId/usage"
    fun terminal(id: String) = "$TERMINALS/$id"
    fun terminalSize(id: String) = "$TERMINALS/$id/size"

    /** WebSocket: metin çerçeveleri iki yönde de terminal verisidir. */
    fun terminalConnect(id: String) = "$TERMINALS/$id/connect"
    fun job(id: String) = "$JOBS/$id"
    fun jobApprove(id: String) = "$JOBS/$id/approve"
    fun jobRollback(id: String) = "$JOBS/$id/rollback"
    fun jobUndoRollback(id: String) = "$JOBS/$id/undo-rollback"
    fun permission(permissionId: String) = "/api/permissions/$permissionId"
    fun form(formId: String) = "/api/forms/$formId"
}
