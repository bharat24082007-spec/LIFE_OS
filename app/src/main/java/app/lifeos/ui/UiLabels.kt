package app.lifeos.ui

import androidx.compose.runtime.Composable
import app.lifeos.R

@Composable
internal fun uiLabel(label: String): String {
    val resource = when (label) {
        "Academic obligation" -> R.string.ui_academic_obligation
        "All" -> R.string.ui_all
        "Application deadline" -> R.string.ui_application_deadline
        "Approved notification" -> R.string.ui_approved_notification
        "Archive" -> R.string.ui_archive
        "Archived" -> R.string.ui_archived
        "Audio" -> R.string.ui_audio
        "Completed" -> R.string.ui_completed
        "Daily check" -> R.string.ui_daily_check
        "Dark" -> R.string.ui_dark
        "Dismissed" -> R.string.ui_dismissed
        "Document" -> R.string.ui_document
        "Education" -> R.string.ui_education
        "Enter a location" -> R.string.ui_enter_location
        "Evening" -> R.string.ui_evening
        "Favorites" -> R.string.ui_favorites
        "Follow-up" -> R.string.ui_follow_up
        "High" -> R.string.ui_high
        "In progress" -> R.string.ui_in_progress
        "Later" -> R.string.ui_later
        "Leave a location" -> R.string.ui_leave_location
        "Light" -> R.string.ui_light
        "Link" -> R.string.ui_link
        "Low" -> R.string.ui_low
        "Manual run" -> R.string.ui_manual_run
        "Morning" -> R.string.ui_morning
        "New capture" -> R.string.ui_new_capture
        "Next seven days" -> R.string.ui_next_seven_days
        "No due date" -> R.string.ui_no_due_date
        "Normal" -> R.string.ui_normal
        "Note" -> R.string.ui_note
        "Notification" -> R.string.ui_notification
        "Offline" -> R.string.ui_offline
        "Open" -> R.string.ui_open
        "OpenAI-compatible" -> R.string.ui_openai_compatible
        "Other" -> R.string.ui_other
        "Overdue" -> R.string.ui_overdue
        "Paired Ollama" -> R.string.ui_paired_ollama
        "Pending response" -> R.string.ui_pending_response
        "Pending" -> R.string.ui_pending
        "Personal promise" -> R.string.ui_personal_promise
        "Personal" -> R.string.ui_personal
        "Processing" -> R.string.ui_processing
        "Ready" -> R.string.ui_ready
        "Receipts" -> R.string.ui_receipts
        "Record an insight" -> R.string.ui_record_insight
        "Request" -> R.string.ui_request
        "Screenshot" -> R.string.ui_screenshot
        "Shared text" -> R.string.ui_shared_text
        "Shopping" -> R.string.ui_shopping
        "Suggest a task" -> R.string.ui_suggest_task
        "Suggested" -> R.string.ui_suggested
        "System" -> R.string.ui_system
        "Task completed" -> R.string.ui_task_completed
        "Task due soon" -> R.string.ui_task_due_soon
        "Technology" -> R.string.ui_technology
        "Text extraction failed" -> R.string.ui_text_extraction_failed
        "Today" -> R.string.ui_today
        "Trash" -> R.string.ui_trash
        "Travel" -> R.string.ui_travel
        "Work" -> R.string.ui_work
        "Battery at or below threshold" -> R.string.ui_battery_trigger
        "While charging" -> R.string.ui_while_charging
        else -> return label
    }
    return uiText(resource)
}
