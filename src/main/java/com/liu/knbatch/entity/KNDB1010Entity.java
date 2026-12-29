package com.liu.knbatch.entity;

/**
 * 课程信息实体类
 * 
 * @author Liu
 * @version 1.0.0
 */
public class KNDB1010Entity {
    
    private String stuId;           // 学生ID
    private String stuName;
    private String subjectId;       // 科目ID
    private String subjectName;
    private String subjectSubId;    // 旧级别ID（课程表里的）
    private String subjectSubName;  // 旧级别名称
    private String newSubjectSubId;    // 新级别ID（档案里最新的）
    private String newSubjectSubName;  // 新级别名称
    private int lessonType;         // 课程类型：0 课结算、1 月计划、2 月加课
    private String lsnFeeId;        // 课费编号，没有课费时为 null
    private double lsnFee;          // 旧课费
    private double newLsnFee;       // 新课费
    private String schedualDate;    // 排课日期
    private String lessonId;        // 课程ID
    // private String teacherId;       // 教师ID
    // private String status;          // 状态
    // private Date createTime;        // 创建时间
    // private Date updateTime;        // 更新时间
    
    // 构造函数
    public KNDB1010Entity() {}
    
    public KNDB1010Entity(String stuId, String subjectId, String subjectSubId) {
        this.stuId = stuId;
        this.subjectId = subjectId;
        this.subjectSubId = subjectSubId;
    }
    
    // Getter和Setter方法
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
    
    public String getSubjectName() {
        return subjectName;
    }

    public void setSubjectName(String subjectName) {
        this.subjectName = subjectName;
    }
    
    public void setSubjectId(String subjectId) {
        this.subjectId = subjectId;
    }
    
    public String getSubjectSubId() {
        return subjectSubId;
    }
    
    public String getSubjectSubName() {
        return subjectSubName;
    }

    public void setSubjectSubName(String subjectSubName) {
        this.subjectSubName = subjectSubName;
    }
    
    public void setSubjectSubId(String subjectSubId) {
        this.subjectSubId = subjectSubId;
    }
    
    public String getSchedualDate() {
        return schedualDate;
    }
    
    public void setSchedualDate(String schedualDate) {
        this.schedualDate = schedualDate;
    }
    
    public String getLessonId() {
        return lessonId;
    }
    
    public void setLessonId(String lessonId) {
        this.lessonId = lessonId;
    }
    
    public String getNewSubjectSubId() {
        return newSubjectSubId;
    }
    
    public void setNewSubjectSubId(String newSubjectSubId) {
        this.newSubjectSubId = newSubjectSubId;
    }
    
    public String getNewSubjectSubName() {
        return newSubjectSubName;
    }
    
    public void setNewSubjectSubName(String newSubjectSubName) {
        this.newSubjectSubName = newSubjectSubName;
    }
    
    public int getLessonType() {
        return lessonType;
    }
    
    public void setLessonType(int lessonType) {
        this.lessonType = lessonType;
    }
    
    public String getLsnFeeId() {
        return lsnFeeId;
    }
    
    public void setLsnFeeId(String lsnFeeId) {
        this.lsnFeeId = lsnFeeId;
    }
    
    public double getLsnFee() {
        return lsnFee;
    }
    
    public void setLsnFee(double lsnFee) {
        this.lsnFee = lsnFee;
    }
    
    public double getNewLsnFee() {
        return newLsnFee;
    }
    
    public void setNewLsnFee(double newLsnFee) {
        this.newLsnFee = newLsnFee;
    }
    
    // public String getTeacherId() {
    //     return teacherId;
    // }
    
    // public void setTeacherId(String teacherId) {
    //     this.teacherId = teacherId;
    // }
    
    // public String getStatus() {
    //     return status;
    // }
    
    // public void setStatus(String status) {
    //     this.status = status;
    // }
    
    // public Date getCreateTime() {
    //     return createTime;
    // }
    
    // public void setCreateTime(Date createTime) {
    //     this.createTime = createTime;
    // }
    
    // public Date getUpdateTime() {
    //     return updateTime;
    // }
    
    // public void setUpdateTime(Date updateTime) {
    //     this.updateTime = updateTime;
    // }
    
    @Override
    public String toString() {
        return "KNDB1010Entity{" +
                "stuId='" + stuId + '\'' +
                ", subjectId='" + subjectId + '\'' +
                ", subjectSubId='" + subjectSubId + '\'' +
                ", schedualDate='" + schedualDate + '\'' +
                ", lessonId='" + lessonId + '\'' +
                // ", teacherId='" + teacherId + '\'' +
                // ", status='" + status + '\'' +
                // ", createTime=" + createTime +
                // ", updateTime=" + updateTime +
                '}';
    }
}