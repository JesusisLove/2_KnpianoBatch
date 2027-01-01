package com.liu.knbatch.dao;

import com.liu.knbatch.entity.KNDB1010Entity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * KNDB1010 钢琴课程级别矫正 数据访问接口
 * 
 * @author Liu
 * @version 1.0.0
 */
@Mapper
public interface KNDB1010Dao {

    /**
     * 查找修正对象：级别和学生最新档案不一致、还没有付钱的课
     *
     * @param targetMonth 目标月份 (格式: yyyy-MM)，只能是当前月
     */
    List<KNDB1010Entity> getLessonListToFix(@Param("targetMonth") String targetMonth);

    /** 更新课程表的级别 */
    int updateLessonSubjectSubId(@Param("lessonId") String lessonId,
                                 @Param("newSubjectSubId") String newSubjectSubId);

    /** 更新课费表的课费 */
    int updateLsnFee(@Param("lsnFeeId") String lsnFeeId,
                     @Param("lessonId") String lessonId,
                     @Param("newFee") double newFee);
}
