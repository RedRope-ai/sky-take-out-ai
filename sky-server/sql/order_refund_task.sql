-- 管理端取消/拒单后的退款待办。事务里只插这条记录，定时任务再调退款。
-- 在 sky_take_out 库执行一次。

CREATE TABLE IF NOT EXISTS order_refund_task (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL COMMENT '订单id',
  order_number VARCHAR(50) NOT NULL COMMENT '订单号',
  amount DECIMAL(10,2) NOT NULL COMMENT '退款金额',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0待退款 1成功 2失败',
  retry_count INT NOT NULL DEFAULT 0,
  next_retry_time DATETIME NOT NULL,
  last_error VARCHAR(500) DEFAULT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_order (order_id),
  KEY idx_status_time (status, next_retry_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
