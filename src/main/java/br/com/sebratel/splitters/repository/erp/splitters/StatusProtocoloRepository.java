package br.com.sebratel.splitters.repository.erp.splitters;

import br.com.sebratel.splitters.model.ErpContract;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Status real de um protocolo no banco da Voalle. */
@Repository
public interface StatusProtocoloRepository extends JpaRepository<ErpContract, Long> {

    @Query(value = """
            SELECT ai.incident_status_id
              FROM erp.assignment_incidents ai
             WHERE ai.assignment_id = :assignmentId
            """, nativeQuery = true)
    List<Integer> findStatusIds(@Param("assignmentId") Long assignmentId);
}
