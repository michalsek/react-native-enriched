package com.swmansion.enriched.textinput.events

import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.WritableMap
import com.facebook.react.uimanager.events.Event

class OnRequestStyleHeightsResultEvent(
  surfaceId: Int,
  viewId: Int,
  private val requestId: Int,
  private val heights: List<Double>,
  private val experimentalSynchronousEvents: Boolean,
) : Event<OnRequestStyleHeightsResultEvent>(surfaceId, viewId) {
  override fun getEventName(): String = EVENT_NAME

  override fun getEventData(): WritableMap {
    val heightsArray = Arguments.createArray()
    heights.forEach { heightsArray.pushDouble(it) }

    val eventData: WritableMap = Arguments.createMap()
    eventData.putInt("requestId", requestId)
    eventData.putArray("heights", heightsArray)
    return eventData
  }

  override fun experimental_isSynchronous(): Boolean = experimentalSynchronousEvents

  companion object {
    const val EVENT_NAME: String = "onRequestStyleHeightsResult"
  }
}
