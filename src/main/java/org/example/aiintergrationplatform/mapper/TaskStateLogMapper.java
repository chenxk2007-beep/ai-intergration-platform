package org.example.aiintergrationplatform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.aiintergrationplatform.entity.TaskStateLog;

import java.util.List;

/**
 * 操作 task_state_log 表的 Mapper（只追加、不修改）。
 */
@Mapper
public interface TaskStateLogMapper extends BaseMapper<TaskStateLog> {

    @Insert("""
            INSERT INTO task_state_log (task_id, from_state, to_state, event, detail, created_at)
            VALUES (#{taskId}, #{fromState,jdbcType=VARCHAR}, #{toState}, #{event}, #{detail,jdbcType=VARCHAR}, #{createdAt})
            """)
    int insert(TaskStateLog log);

    @Select("""
            SELECT id, task_id, from_state, to_state, event, detail, created_at
            FROM task_state_log
            WHERE task_id = #{taskId}
            ORDER BY id ASC
            """)
    List<TaskStateLog> selectByTaskId(@Param("taskId") String taskId);
}
