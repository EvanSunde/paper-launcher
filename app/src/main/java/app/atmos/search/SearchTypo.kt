package app.atmos.search

/** Is [target]'s prefix of [length] at most one edit (including a swap) away? */
internal fun withinOneSearchEdit(query: String, target: String, length: Int): Boolean {
    val n = query.length
    if (length !in 0..target.length || kotlin.math.abs(n - length) > 1) return false
    val shortest = minOf(n, length)
    var i = 0
    while (i < shortest && query[i] == target[i]) i++
    if (i == shortest) return true
    if (n != length) {
        val qi = i + if (n > length) 1 else 0
        val ti = i + if (length > n) 1 else 0
        return query.regionMatches(qi, target, ti, n - qi)
    }
    if (query.regionMatches(i + 1, target, i + 1, n - i - 1)) return true
    return i + 1 < n && query[i] == target[i + 1] && query[i + 1] == target[i] &&
        query.regionMatches(i + 2, target, i + 2, n - i - 2)
}
