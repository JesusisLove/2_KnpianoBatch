package com.liu.knbatch.dao;

import com.liu.knbatch.entity.KNDB2040Entity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.sql.Date;
import java.util.List;
import java.util.Map;

/**
 * KNDB2040 学生指定月课费金额修正 Mapper 接口
 *
 * @author Liu
 * @version 1.0.0
 */
@Mapper
public interface KNDB2040Dao {

    /** 取在课学生列表（del_flg=0） */
    List<Map<String, String>> getActiveStudentList();

    /** 取学生正在学习的科目列表 */
    List<Map<String, String>> getSubjectListByStuId(@Param("stuId") String stuId);

    /** 取学生当前子科目信息（pay_style / minutes_per_lsn / year_lsn_cnt 等） */
    KNDB2040Entity getCurrentSubjectInfo(
            @Param("stuId") String stuId,
            @Param("subjectId") String subjectId);

    /** 取升级候补子科目列表（数值比较，保留 ≥ 当前子科目；价格取起价年度） */
    List<Map<String, Object>> getCandidateSubEdaList(
            @Param("subjectId") String subjectId,
            @Param("currentSubjectSubId") String currentSubjectSubId,
            @Param("startYear") int startYear);

    /** 取起价年度的枝番标准价格 */
    Map<String, Object> getSubjectPrice(
            @Param("subjectId") String subjectId,
            @Param("subjectSubId") String subjectSubId,
            @Param("startYear") int startYear);

    /** 取执行失败时给用户的邮件里用的名称（stuName / subjectName / subjectSubName） */
    Map<String, String> getNamesForMail(
            @Param("stuId") String stuId,
            @Param("subjectId") String subjectId,
            @Param("subjectSubId") String subjectSubId,
            @Param("startYear") int startYear);

    /** 取这次升级已经登记的档案（没有登记过时返回 null） */
    KNDB2040Entity getRegisteredDocument(
            @Param("stuId") String stuId,
            @Param("subjectId") String subjectId,
            @Param("subjectSubId") String subjectSubId,
            @Param("adjustedDate") Date adjustedDate);

    /** 取下一条档案的调整日期（没有下一条时返回 null，即半封闭区间） */
    Date getNextAdjustedDate(
            @Param("stuId") String stuId,
            @Param("subjectId") String subjectId,
            @Param("adjustedDate") Date adjustedDate);

    /** INSERT 学生档案新记录（STEP 1） */
    void insertStudentDocument(@Param("doc") KNDB2040Entity doc);

    /**
     * 取修正范围内需要修正的已支付课费（一笔课费一行）
     * 返回：lsnFeeId / lsnMonth / lessonType / feeBefore（应支付 修正前）/ feeAfter（应支付 修正后）/ lsnPay（已支付）
     */
    List<Map<String, Object>> getPaidFeeList(
            @Param("stuId") String stuId,
            @Param("subjectId") String subjectId,
            @Param("newSubjectSubId") String newSubjectSubId,
            @Param("unitPrice") double unitPrice,
            @Param("startDate") Date startDate,
            @Param("nextAdjustedDate") Date nextAdjustedDate);

    /** 取区间里要修正的课（STEP 2、STEP 3 用。已经付了钱的课，只包括 paidFeeIds 里的） */
    List<KNDB2040Entity> getLessonListToFix(
            @Param("stuId") String stuId,
            @Param("subjectId") String subjectId,
            @Param("startDate") Date startDate,
            @Param("nextAdjustedDate") Date nextAdjustedDate,
            @Param("paidFeeIds") List<String> paidFeeIds);

    /** UPDATE 课费金额（STEP 3） */
    void updateLsnFee(
            @Param("lsnFeeId") String lsnFeeId,
            @Param("lessonId") String lessonId,
            @Param("newFee") double newFee);

    /** UPDATE 课程表子科目ID（STEP 2） */
    void updateLessonSubjectSubId(
            @Param("lessonId") String lessonId,
            @Param("newSubjectSubId") String newSubjectSubId);
}
