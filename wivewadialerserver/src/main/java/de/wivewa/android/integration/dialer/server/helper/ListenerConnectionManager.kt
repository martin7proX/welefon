/*
 * wivewa-dialer-android - a dialer application for Android with APIs
 * Copyright (C) 2023 - 2026 Jonas Lochmann
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see https://www.gnu.org/licenses/.
 */
package de.wivewa.android.integration.dialer.server.helper

import android.content.*
import android.content.pm.PackageManager.NameNotFoundException
import android.os.IBinder
import de.wivewa.android.integration.dialer.CallInfo
import de.wivewa.android.integration.dialer.DialerIntegrationActions
import de.wivewa.android.integration.dialer.WivewaDialerListener
import de.wivewa.android.integration.dialer.server.configuration.ClientApp
import de.wivewa.android.integration.dialer.server.configuration.ConfigurationChangeListener
import de.wivewa.android.integration.dialer.server.configuration.ConfigurationStorage
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ListenerConnectionManager (private val context: Context) {
    internal sealed class State {
        object Stopped: State()
        data class Running(
            val unprocessedAppListChanges: Boolean,
            val peerStatuses: Map<String, PeerStatus>
        ): State()
    }

    internal sealed class PeerStatus {
        abstract val connection: ServiceConnection?

        data class Connecting(val queuedItems: List<Message>, override val connection: ServiceConnection): PeerStatus()
        class Connected(val api: WivewaDialerListener, val executor: ExecutorService, override val connection: ServiceConnection): PeerStatus()
        object ConnectionBroken: PeerStatus() { override val connection: ServiceConnection? = null }
    }

    internal sealed class Message {
        class CallUpdated(val info: CallInfo): Message()
        class CallDone(val info: CallInfo): Message()
        class QueryNumber(
            val phoneNumber: String,
            val result: CancellableContinuation<String?>,
            val referenceCounter: AtomicInteger
        ): Message() {
            override fun newRef() {
                referenceCounter.incrementAndGet()
            }

            override fun free() {
                if (referenceCounter.decrementAndGet() == 0) {
                    result.resume(null)
                }
            }
        }

        open fun newRef() {/* do nothing */}
        open fun free() {/* do nothing */}
    }

    private var state: State = State.Stopped

    private val configurationStorage = ConfigurationStorage.with(context)

    private val configurationChangeListener: ConfigurationChangeListener = { reportChange() }
    private val configurationChangeReceiver = object: BroadcastReceiver() {
        override fun onReceive(p0: Context?, p1: Intent?) {
            reportChange()
        }
    }

    fun start(): Unit = synchronized(this) {
        if (state == State.Stopped) {
            configurationStorage.addListener(configurationChangeListener)

            context.registerReceiver(configurationChangeReceiver, IntentFilter(Intent.ACTION_PACKAGE_ADDED))
            context.registerReceiver(configurationChangeReceiver, IntentFilter(Intent.ACTION_PACKAGE_REMOVED))

            state = State.Running(
                unprocessedAppListChanges = true,
                peerStatuses = emptyMap()
            )
        }
    }

    fun stop(): Unit = synchronized(this) {
        val oldState = state

        if (oldState is State.Running) {
            configurationStorage.removeListener(configurationChangeListener)
            context.unregisterReceiver(configurationChangeReceiver)

            oldState.peerStatuses.values.forEach {
                it.connection?.let { context.unbindService(it) }

                if (it is PeerStatus.Connected) {
                    // will finish pending tasks

                    it.executor.shutdown()
                }
            }

            state = State.Stopped
        }
    }

    fun sendCallUpdated(callInfo: CallInfo) {
        send(Message.CallUpdated(callInfo))
    }

    fun sendCallDone(callInfo: CallInfo) {
        send(Message.CallDone(callInfo))
    }

    suspend fun queryNumber(number: String): String? = suspendCancellableCoroutine {
        send(Message.QueryNumber(
            number,
            it,
            AtomicInteger(1)
        ))
    }

    private fun send(message: Message): Unit = synchronized(this) {
        updateConnections()

        val currentState = state as? State.Running

        if (currentState != null) {
            state = currentState.copy(
                peerStatuses = currentState.peerStatuses.mapValues { (_, peerStatus) ->
                    when (peerStatus) {
                        is PeerStatus.Connecting -> {
                            message.newRef()

                            peerStatus.copy(
                                queuedItems = peerStatus.queuedItems + message
                            )
                        }
                        is PeerStatus.Connected -> {
                            message.newRef()

                            peerStatus.also {
                                it.executor.submit {
                                    dispatchSync(it.api, message)
                                }
                            }
                        }
                        is PeerStatus.ConnectionBroken -> peerStatus
                    }
                }
            )
        }

        message.free()
    }

    private fun reportChange() {
        synchronized(this) {
            val oldState = state

            if (oldState is State.Running) {
                state = oldState.copy(unprocessedAppListChanges = true)
            }
        }
    }

    private fun updateConnections() {
        synchronized(this) {
            var currentState = state as? State.Running ?: return

            try {
                if (currentState.unprocessedAppListChanges) {
                    val validClients = configurationStorage.getConfig().allowedClients.filter {
                        try {
                            it.doesMatchInstalledApp(
                                ClientApp.fromPackage(
                                    context.packageManager,
                                    it.packageName
                                )
                            )
                        } catch (_: NameNotFoundException) {
                            false
                        }
                    }

                    val validClientPackageNames = validClients.map { it.packageName }.toSet()

                    kotlin.run {
                        // close obsolete connections
                        val removedClientPackages =
                            currentState.peerStatuses.filter { !validClientPackageNames.contains(it.key) }

                        if (removedClientPackages.isNotEmpty()) {
                            currentState = currentState.copy(
                                peerStatuses = currentState.peerStatuses.filterKeys {
                                    !removedClientPackages.contains(
                                        it
                                    )
                                }
                            )

                            removedClientPackages.values.forEach {
                                it.connection?.let { context.unbindService(it) }

                                if (it is PeerStatus.Connected) it.executor.shutdown()
                            }
                        }
                    }

                    kotlin.run {
                        // open new connections
                        val newPackageNames = validClientPackageNames - currentState.peerStatuses.keys

                        newPackageNames.forEach { newPackageName ->
                            currentState = currentState.copy(
                                peerStatuses = currentState.peerStatuses + Pair(newPackageName, createServiceConnection(newPackageName))
                            )
                        }
                    }
                }
            } finally {
                state = currentState
            }
        }
    }

    private fun dispatchSync(api: WivewaDialerListener, message: Message) {
        try {
            when (message) {
                is Message.CallUpdated -> api.onCallUpdated(message.info)
                is Message.CallDone -> api.onCallEnded(message.info)
                is Message.QueryNumber -> try {
                    api.queryContactName(message.phoneNumber)?.let {
                        message.result.resume(it)
                    }
                } catch (ex: Exception) {
                    message.result.resumeWithException(ex)
                } finally {
                    message.free()
                }
            }
        } catch (_: Exception) {
            // ignore
        }
    }

    private fun createServiceConnection(packageName: String): PeerStatus {
        val connection = object: ServiceConnection {
            override fun onServiceConnected(p0: ComponentName?, binder: IBinder) {
                val api = WivewaDialerListener.Stub.asInterface(binder)

                synchronized(this@ListenerConnectionManager) {
                    val oldState = state

                    if (oldState is State.Running) {
                        val oldPeer = oldState.peerStatuses[packageName]

                        if (oldPeer != null && oldPeer is PeerStatus.Connecting) {
                            val executor = Executors.newSingleThreadExecutor()

                            oldPeer.queuedItems.forEach { item ->
                                executor.submit { dispatchSync(api, item) }
                            }

                            state = oldState.copy(
                                peerStatuses = oldState.peerStatuses + Pair(
                                    packageName,
                                    PeerStatus.Connected(
                                        executor = executor,
                                        connection = this,
                                        api = api
                                    )
                                )
                            )
                        } else context.unbindService(this)
                    } else context.unbindService(this)
                }
            }

            override fun onNullBinding(name: ComponentName?) {
                super.onNullBinding(name)

                synchronized(this@ListenerConnectionManager) {
                    val oldState = state

                    if (oldState is State.Running) {
                        val oldPeer = oldState.peerStatuses[packageName]

                        if (oldPeer != null && oldPeer is PeerStatus.Connecting) {
                            oldPeer.queuedItems.forEach { it.free() }

                            state = oldState.copy(
                                peerStatuses = oldState.peerStatuses + Pair(
                                    packageName,
                                    PeerStatus.ConnectionBroken
                                )
                            )

                            context.unbindService(this)
                        }
                    }
                }
            }

            override fun onServiceDisconnected(p0: ComponentName?) {
                synchronized(this@ListenerConnectionManager) {
                    val oldState = state

                    if (oldState is State.Running) {
                        val oldPeer = oldState.peerStatuses[packageName]

                        if (oldPeer != null && oldPeer is PeerStatus.Connected) {
                            state = oldState.copy(
                                peerStatuses = oldState.peerStatuses + Pair(
                                    packageName,
                                    PeerStatus.Connecting(emptyList(), this)
                                )
                            )
                        }
                    }
                }
            }

            override fun onBindingDied(name: ComponentName?) {
                super.onBindingDied(name)

                synchronized(this@ListenerConnectionManager) {
                    val oldState = state

                    if (oldState is State.Running) {
                        val oldPeer = oldState.peerStatuses[packageName]

                        if (oldPeer is PeerStatus.Connecting || oldPeer is PeerStatus.Connected) {
                            if (oldPeer is PeerStatus.Connecting) {
                                oldPeer.queuedItems.forEach { it.free() }
                            }

                            state = oldState.copy(
                                peerStatuses = oldState.peerStatuses + Pair(
                                    packageName,
                                    PeerStatus.ConnectionBroken
                                )
                            )

                            context.unbindService(this)
                        }
                    }
                }
            }
        }

        val intent = Intent(DialerIntegrationActions.ACTION_LISTENER_SERVICE)
            .setPackage(packageName)

        try {
            if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
                context.unbindService(connection)

                throw ActivityNotFoundException()
            }

            return PeerStatus.Connecting(
                queuedItems = emptyList(),
                connection = connection
            )
        } catch (_: ActivityNotFoundException) {
            return PeerStatus.ConnectionBroken
        }
    }
}