package com.liu.knbatch.dao;

import com.liu.knbatch.entity.KNDB3020Entity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * KNDB3020 年度固定总课时更新 数据访问接口
 *
 * @author Liu
 * @version 1.0.0
 */
@Mapper
public interface KNDB3020Dao {

    /**
     * 要更新的最新档案（每个学生、每个科目最多一条）
     *
     * @param prevYearEnd 前一年度的 12 月 31 日
     */
    List<KNDB3020Entity> getDocsToUpdate(@Param("prevYearEnd") LocalDate prevYearEnd);

    /**
     * 最新的日期登记了两个以上级别的科目（不更新，只提醒），一个级别一条
     *
     * @param prevYearEnd 前一年度的 12 月 31 日
     */
    List<KNDB3020Entity> getSameDayDocs(@Param("prevYearEnd") LocalDate prevYearEnd);

    /**
     * 同一个学生、同一个科目，日期更晚的档案（提前登记的新年度档案）
     */
    List<KNDB3020Entity> getLaterDocs(@Param("stuId") String stuId, @Param("subjectId") String subjectId,
            @Param("adjustedDate") LocalDate adjustedDate);

    /**
     * 按主键更新固定总课时
     *
     * @return 更新件数
     */
    int updateYearLsnCnt(@Param("doc") KNDB3020Entity doc, @Param("yearLsnCnt") int yearLsnCnt);
}
