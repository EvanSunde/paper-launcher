package app.atmos.ui.home

/** Keep the requested size on wide screens; compress the spacing before reducing icon size. */
internal fun dockCellSize(availableDp: Float, apps: Int, iconDp: Int): Float {
    val maxCell = ((availableDp - 40f) / apps.coerceAtLeast(1)).coerceAtLeast(1f)
    return (iconDp.coerceIn(38, 70) + 14f).coerceAtLeast(48f).coerceAtMost(maxCell)
}
