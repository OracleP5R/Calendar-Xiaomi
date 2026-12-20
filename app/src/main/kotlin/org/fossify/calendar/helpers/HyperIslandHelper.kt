package org.fossify.calendar.helpers

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import org.fossify.calendar.R
import org.fossify.calendar.models.Event
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.fossify.commons.extensions.showErrorToast

/**
 * Attaches Xiaomi Hyper Island (超级岛, also known as "Focus Notification") payloads to event
 * reminder notifications.
 *
 * On HyperOS devices a notification is rendered inside the status bar island when its extras
 * contain the `miui.focus.param` JSON string together with the `miui.focus.pics` and
 * `miui.focus.actions` bundles. Devices without Hyper Island support simply ignore these
 * extras and keep showing the regular notification.
 *
 * See https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2131
 */
object HyperIslandHelper {

    private const val FOCUS_PARAM = "miui.focus.param"
    private const val FOCUS_PICS = "miui.focus.pics"
    private const val FOCUS_ACTIONS = "miui.focus.actions"

    private const val PIC_PREFIX = "miui.focus.pic_"
    private const val ACTION_PREFIX = "miui.focus.action_"

    private const val PIC_KEY_APP_ICON = "app_icon"
    private const val ACTION_KEY_SNOOZE = "snooze"
    private const val ACTION_KEY_MARK_COMPLETED = "mark_completed"

    private const val BUSINESS = "event_reminder"
    private const val PROTOCOL_VERSION = 3

    // actionIntentType values understood by HyperOS: 1 = Activity, 2 = Broadcast, 3 = Service
    const val INTENT_TYPE_ACTIVITY = 1
    const val INTENT_TYPE_SERVICE = 3

    /**
     * Attaches the Hyper Island payload described by [event] to an already built [notification].
     * The payload mirrors the notification content and reuses its snooze and mark-completed
     * actions, so the island stays interactive.
     */
    fun addIslandPayload(
        notification: Notification,
        context: Context,
        event: Event,
        content: String,
        snoozeIntent: PendingIntent,
        snoozeIntentType: Int,
        markCompletedIntent: PendingIntent?
    ) {
        val paramJson = buildParamJson(context, event, content, snoozeIntentType, markCompletedIntent != null)
            ?: return

        val picsBundle = Bundle().apply {
            putParcelable(
                PIC_PREFIX + PIC_KEY_APP_ICON,
                Icon.createWithResource(context, R.drawable.ic_calendar_vector)
            )
        }

        val actionsBundle = Bundle().apply {
            putParcelable(
                ACTION_PREFIX + ACTION_KEY_SNOOZE,
                Notification.Action.Builder(
                    Icon.createWithResource(context, org.fossify.commons.R.drawable.ic_snooze_vector),
                    context.getString(org.fossify.commons.R.string.snooze),
                    snoozeIntent
                ).build()
            )

            if (markCompletedIntent != null) {
                putParcelable(
                    ACTION_PREFIX + ACTION_KEY_MARK_COMPLETED,
                    Notification.Action.Builder(
                        Icon.createWithResource(context, R.drawable.ic_task_vector),
                        context.getString(R.string.mark_completed),
                        markCompletedIntent
                    ).build()
                )
            }
        }

        notification.extras.putBundle(FOCUS_PICS, picsBundle)
        notification.extras.putBundle(FOCUS_ACTIONS, actionsBundle)
        notification.extras.putString(FOCUS_PARAM, paramJson)
    }

    private fun buildParamJson(
        context: Context,
        event: Event,
        content: String,
        snoozeIntentType: Int,
        hasMarkCompletedAction: Boolean
    ): String? {
        val timeLabel = getTimeLabel(context, event)

        return try {
            val paramV2 = JSONObject().apply {
                put("protocol", PROTOCOL_VERSION)
                put("business", BUSINESS)
                put("updatable", true)
                put("ticker", event.title)
                put("enableFloat", true)
                put("isShowNotification", true)
                put("islandFirstFloat", true)
                put("baseInfo", buildBaseInfo(event, content, timeLabel, snoozeIntentType, hasMarkCompletedAction))
                put("hintInfo", buildHintInfo(timeLabel, snoozeIntentType))
                put("actions", buildActionDefinitions(context, snoozeIntentType, hasMarkCompletedAction))
                put("param_island", buildParamIsland(context, event))
            }

            JSONObject().put("param_v2", paramV2).toString()
        } catch (e: JSONException) {
            context.showErrorToast(e)
            null
        }
    }

    private fun buildBaseInfo(
        event: Event,
        content: String,
        timeLabel: String,
        snoozeIntentType: Int,
        hasMarkCompletedAction: Boolean
    ) = JSONObject().apply {
        put("type", 1)
        put("title", event.title)
        put("subTitle", timeLabel)
        put("content", content)
        put("actions", buildActionRefs(snoozeIntentType, hasMarkCompletedAction))
    }

    private fun buildHintInfo(timeLabel: String, snoozeIntentType: Int) = JSONObject().apply {
        put("type", 1)
        put("title", timeLabel)
        put("actionInfo", JSONObject().apply {
            put("actionIntent", ACTION_PREFIX + ACTION_KEY_SNOOZE)
            put("actionIntentType", snoozeIntentType)
        })
    }

    private fun buildActionRefs(snoozeIntentType: Int, hasMarkCompletedAction: Boolean) = JSONArray().apply {
        put(JSONObject().apply {
            put("actionIntent", ACTION_PREFIX + ACTION_KEY_SNOOZE)
            put("actionIntentType", snoozeIntentType)
        })
        if (hasMarkCompletedAction) {
            put(JSONObject().apply {
                put("actionIntent", ACTION_PREFIX + ACTION_KEY_MARK_COMPLETED)
                put("actionIntentType", INTENT_TYPE_SERVICE)
            })
        }
    }

    private fun buildActionDefinitions(
        context: Context,
        snoozeIntentType: Int,
        hasMarkCompletedAction: Boolean
    ) = JSONArray().apply {
        put(JSONObject().apply {
            put("type", 0)
            put("action", ACTION_PREFIX + ACTION_KEY_SNOOZE)
            put("actionIntentType", snoozeIntentType)
            put("actionTitle", context.getString(org.fossify.commons.R.string.snooze))
        })
        if (hasMarkCompletedAction) {
            put(JSONObject().apply {
                put("type", 0)
                put("action", ACTION_PREFIX + ACTION_KEY_MARK_COMPLETED)
                put("actionIntentType", INTENT_TYPE_SERVICE)
                put("actionTitle", context.getString(R.string.mark_completed))
            })
        }
    }

    private fun buildParamIsland(context: Context, event: Event): JSONObject {
        val leftTitle: String
        val leftContent: String?
        if (event.getIsAllDay()) {
            leftTitle = context.getString(R.string.all_day)
            leftContent = null
        } else {
            leftTitle = Formatter.getTimeFromTS(context, event.startTS)
            leftContent = Formatter.getTimeFromTS(context, event.endTS).takeIf { it != leftTitle }
        }

        val leftTextInfo = JSONObject().apply {
            put("title", leftTitle)
            if (leftContent != null) {
                put("content", leftContent)
            }
        }

        val rightTextInfo = JSONObject().apply {
            put("title", event.title)
            val location = event.location.trim()
            if (location.isNotEmpty()) {
                put("content", location)
            }
        }

        val bigIslandArea = JSONObject().apply {
            put("imageTextInfoLeft", JSONObject().apply {
                put("type", 1)
                put("textInfo", leftTextInfo)
            })
            put("imageTextInfoRight", JSONObject().apply {
                put("type", 2)
                put("textInfo", rightTextInfo)
            })
        }

        val smallIslandArea = JSONObject().apply {
            put("picInfo", JSONObject().apply {
                put("type", 1)
                put("pic", PIC_PREFIX + PIC_KEY_APP_ICON)
            })
        }

        return JSONObject().apply {
            put("islandProperty", 1)
            put("islandPriority", 2)
            put("bigIslandArea", bigIslandArea)
            put("smallIslandArea", smallIslandArea)
        }
    }

    private fun getTimeLabel(context: Context, event: Event): String {
        if (event.getIsAllDay()) {
            return context.getString(R.string.all_day)
        }

        val startTime = Formatter.getTimeFromTS(context, event.startTS)
        val endTime = Formatter.getTimeFromTS(context, event.endTS)
        return if (startTime == endTime) startTime else "$startTime \u2013 $endTime"
    }
}
