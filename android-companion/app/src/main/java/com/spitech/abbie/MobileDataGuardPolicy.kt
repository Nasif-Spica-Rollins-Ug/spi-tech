package com.spitech.abbie

/** Pure allow-list and command policy shared by the VPN service and unit tests. */
internal object MobileDataGuardPolicy {
    fun excludedFromVpn(allowedPackages: Set<String>, ownPackage: String): Set<String> =
        allowedPackages + ownPackage

    fun shouldBeBlocked(packageName: String, allowedPackages: Set<String>, ownPackage: String): Boolean =
        packageName != ownPackage && packageName !in allowedPackages

    /** Only an explicit user enable may start a fresh tunnel after service recreation. */
    fun shouldEstablishForCommand(
        explicitEnable: Boolean,
        reconfigure: Boolean,
        tunnelAlreadyRunning: Boolean
    ): Boolean = explicitEnable || (reconfigure && tunnelAlreadyRunning)
}
