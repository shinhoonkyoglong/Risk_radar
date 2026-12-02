package com.riskradar.classifier;

import java.time.LocalDate;

/** 분류할 공시 한 건 ({@code disclosure_staging}). */
record Disclosure(String rceptNo, String corpCode, String title, boolean exchange, LocalDate rceptDate) {
}
