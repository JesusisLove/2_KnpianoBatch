package com.liu.knbatch.util;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * 年末年初的周。元旦所在周的编号每年不同（1、52、53），所以用日期判断，不用周次编号。
 */
public class YearEndWeek {

    /** 1月1日所在那一周的星期一 */
    public static LocalDate newYearMonday(int year) {
        return LocalDate.of(year, 1, 1).with(DayOfWeek.MONDAY);
    }

    /** 是不是跨年那一周：这一周里有12月31日或1月1日 */
    public static boolean isNewYearWeek(LocalDate date) {
        LocalDate monday = date.with(DayOfWeek.MONDAY);
        LocalDate sunday = monday.plusDays(6);
        boolean hasDec31 = !LocalDate.of(monday.getYear(), 12, 31).isAfter(sunday);
        return hasDec31 || monday.equals(newYearMonday(sunday.getYear()));
    }

    /** 是不是新年第二周：1月1日所在那一周的下一周 */
    public static boolean isSecondWeek(LocalDate date) {
        LocalDate monday = date.with(DayOfWeek.MONDAY);
        return monday.equals(newYearMonday(monday.plusDays(6).getYear()).plusWeeks(1));
    }
}
