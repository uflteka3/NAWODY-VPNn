package com.nawody.vpn.vpn

import android.net.VpnService

/** Point d'entrée Android. Aucun tunnel n'est créé tant qu'un moteur réel n'est pas raccordé. */
class NawodyVpnService : VpnService()
