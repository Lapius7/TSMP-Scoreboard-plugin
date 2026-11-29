package org.lapius7.tsmp;

import java.util.Set;

/** エリアの種別。count に含まれる種類だけをそのエリアで数える。progress は進捗(%)の基準。 */
record AreaType(String key, String label, Set<Kind> count, Kind progress) {
    boolean counts(Kind k) { return count.contains(k); }
}
