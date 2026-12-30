package com.liu.knbatch.entity;

import java.time.LocalDate;

/**
 * KNDB3020 年度固定总课时更新 学生档案实体类
 *
 * @author Liu
 * @version 1.0.0
 */
public class KNDB3020Entity {

    private String stuId;           // 学生ID（主键）
    private String stuName;
    private String subjectId;       // 科目ID（主键）
    private String subjectName;
    private String subjectSubId;    // 子科目ID（主键）
    private String subjectSubName;  // 级别名称，查不到时为 null
    private LocalDate adjustedDate; // 变动日期（主键）
    private Integer yearLsnCnt;     // 更新前的固定总课时

    public String getStuId() {
        return stuId;
    }

    public void setStuId(String stuId) {
        this.stuId = stuId;
    }

    public String getStuName() {
        return stuName;
    }

    public void setStuName(String stuName) {
        this.stuName = stuName;
    }

    public String getSubjectId() {
        return subjectId;
    }

    public void setSubjectId(String subjectId) {
        this.subjectId = subjectId;
    }

    public String getSubjectName() {
        return subjectName;
    }

    public void setSubjectName(String subjectName) {
        this.subjectName = subjectName;
    }

    public String getSubjectSubId() {
        return subjectSubId;
    }

    public void setSubjectSubId(String subjectSubId) {
        this.subjectSubId = subjectSubId;
    }

    public String getSubjectSubName() {
        return subjectSubName;
    }

    public void setSubjectSubName(String subjectSubName) {
        this.subjectSubName = subjectSubName;
    }

    public LocalDate getAdjustedDate() {
        return adjustedDate;
    }

    public void setAdjustedDate(LocalDate adjustedDate) {
        this.adjustedDate = adjustedDate;
    }

    public Integer getYearLsnCnt() {
        return yearLsnCnt;
    }

    public void setYearLsnCnt(Integer yearLsnCnt) {
        this.yearLsnCnt = yearLsnCnt;
    }
}
