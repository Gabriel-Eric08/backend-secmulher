package com.secmulher.modules.hr.domain.access;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.secmulher.modules.core.domain.access.AccessControlService;
import com.secmulher.modules.core.domain.access.CategoryAccess;
import com.secmulher.modules.core.infra.entities.User;

// Acesso aos estagiários pela matriz de permissões do core: vale a permissão do usuário na
// categoria nativa cuja table_reference é 'hr_interns' (administradores têm acesso total).
//   ler     -> lista e ficha dos estagiários, com a vigência dos contratos
//   criar   -> cadastrar estagiários
//   editar  -> alterar dados, prorrogar a vigência e registrar o desligamento
//   excluir -> excluir o cadastro
@Service
public class HrAccessService {
    public static final String TABLE_REFERENCE = "hr_interns";

    final AccessControlService accessControl;

    public HrAccessService(AccessControlService accessControl) {
        this.accessControl = accessControl;
    }

    @Transactional(readOnly = true)
    public CategoryAccess access() {
        return accessControl.forNativeTable(TABLE_REFERENCE);
    }

    public void requireRead() {
        access().requireRead();
    }

    public User requireCreate() {
        access().requireCreate();
        return accessControl.requireUser();
    }

    public void requireUpdate() {
        access().requireUpdate();
    }

    public void requireDelete() {
        access().requireDelete();
    }
}
