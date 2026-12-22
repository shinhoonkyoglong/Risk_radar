package com.riskradar.auth.audit;

import org.apache.ibatis.annotations.Mapper;

/** 감사 로그 매퍼 (MyBatis, SQL은 resources/mapper/auth/AuditLogMapper.xml). 쓰기만 한다 */
@Mapper
public interface AuditLogMapper {

    int insert(AuditLog log);
}
