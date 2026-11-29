package org.lapius7.tsmp;

/** 集計項目の指定(スペック文字列を解決したもの)。 */
record Spec(Metric metric, String label, String text) { }
