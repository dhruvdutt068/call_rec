package com.example.callog.presentation.navigation

sealed class Screen(val route: String) {
    object Splash : Screen("splash")
    object Permission : Screen("permission")
    object Onboarding : Screen("onboarding")
    object Auth : Screen("auth")
    object Main : Screen("main")
    object CallDetails : Screen("call_details/{callId}") {
        fun createRoute(callId: Long) = "call_details/$callId"
    }
    object Settings : Screen("settings")
    object DeveloperDashboard : Screen("developer_dashboard")
    object DeveloperLogs : Screen("developer_logs")
    object RecordingDiagnostics : Screen("recording_diagnostics")
    object CallSimulator : Screen("call_simulator")
}
