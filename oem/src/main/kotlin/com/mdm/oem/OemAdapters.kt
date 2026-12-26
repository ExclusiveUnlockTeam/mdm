package com.mdm.oem

/**
 * Optional OEM extension adapter contract.
 */
interface OemAdapter {
    val vendorName: String
    val isAvailable: Boolean
    fun applyVendorBaseline(): Boolean
}

class GenericOemAdapter : OemAdapter {
    override val vendorName: String = "generic"
    override val isAvailable: Boolean = true
    override fun applyVendorBaseline(): Boolean = true
}

/**
 * Parked Samsung Knox adapter placeholder with no Knox SDK dependency.
 */
class KnoxAdapter : OemAdapter {
    override val vendorName: String = "samsung_knox"
    override val isAvailable: Boolean = false
    override fun applyVendorBaseline(): Boolean = false
}
