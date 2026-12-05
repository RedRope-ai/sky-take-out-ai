package com.sky.mapper;

import com.sky.entity.OrderRefundTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderRefundTaskMapper {

    void insert(OrderRefundTask task);

    List<OrderRefundTask> listDue(@Param("now") LocalDateTime now, @Param("limit") int limit);

    void update(OrderRefundTask task);
}
