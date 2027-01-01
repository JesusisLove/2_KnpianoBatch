package com.liu.knbatch.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * KNDB3010 子科目价格年度结转 数据访问接口
 *
 * @author Liu
 * @version 1.0.0
 */
@Mapper
public interface KNDB3010Dao {

    /**
     * 指定年度的子科目记录件数
     */
    int countByYear(@Param("year") int year);

    /**
     * 把来源年度的全部子科目记录复制为新年度（新年度已存在的跳过）
     *
     * @return 插入件数
     */
    int copyToNewYear(@Param("srcYear") int srcYear, @Param("newYear") int newYear);
}
