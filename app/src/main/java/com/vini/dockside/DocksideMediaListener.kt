package com.vini.dockside

import android.service.notification.NotificationListenerService

/**
 * Serviço ouvinte de notificações do Dockside.
 * Registrado no AndroidManifest para permitir o acesso do MediaSessionManager
 * às sessões ativas de mídia (Spotify, YouTube, Crunchyroll, etc.).
 */
class DocksideMediaListener : NotificationListenerService()
