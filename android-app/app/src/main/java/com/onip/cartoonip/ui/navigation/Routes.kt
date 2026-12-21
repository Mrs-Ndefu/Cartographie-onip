package com.onip.cartoonip.ui.navigation

object Routes {
    const val LOGIN = "login"
    const val HOME = "home"
    const val CAPTURE = "capture"
    const val CAPTURE_EDIT = "capture/{householdId}"
    const val CAPTURE_PARCELLE = "capture/parcelle/{householdId}"
    const val REPERAGE = "reperage"
    const val REPERAGE_FORM = "reperage/form"
    const val REPERAGE_FORM_EDIT = "reperage/form/{siteId}"
    const val REPERAGE_FORM_FOR_SITE = "reperage/form/site/{zoneSiteId}"
    const val JOURNAL = "journal"
    const val OVERVIEW = "overview"
    const val PROFILE = "profile"
    const val TEAM = "team"
    const val ATTENDANCE = "attendance"

    fun captureEdit(id: String) = "capture/$id"
    fun captureParcelle(id: String) = "capture/parcelle/$id"
    fun reperageFormEdit(id: String) = "reperage/form/$id"
    fun reperageFormForSite(zoneSiteId: String) = "reperage/form/site/$zoneSiteId"
}
