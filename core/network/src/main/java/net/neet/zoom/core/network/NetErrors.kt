package net.neet.zoom.core.network

import net.neet.zoom.core.common.friendlyMessage

fun networkFailure(t: Throwable): String = friendlyMessage(t)
