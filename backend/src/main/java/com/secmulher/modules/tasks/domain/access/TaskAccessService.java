package com.secmulher.modules.tasks.domain.access;

import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.secmulher.modules.core.domain.access.AccessControlService;
import com.secmulher.modules.core.domain.access.CategoryAccess;
import com.secmulher.modules.core.domain.exceptions.ForbiddenException;
import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.tasks.infra.entities.Task;
import com.secmulher.modules.tasks.infra.entities.TaskGoal;

// Acesso ao módulo de tarefas pela matriz de permissões do core: vale a permissão do usuário na
// categoria nativa cuja table_reference é 'tasks' (administradores têm acesso total).
//   ler     -> metas, tarefas, subtarefas, pendências e histórico
//   criar   -> cadastrar metas e tarefas
//   editar  -> alterar qualquer meta ou tarefa e registrar o acompanhamento
//   excluir -> excluir metas e tarefas
// Responsáveis: quem tem leitura também acompanha (anota, abre e resolve pendências, inicia, pausa,
// retoma, conclui, reabre, cria subtarefas) a tarefa de que é responsável e as subtarefas dela, e todas
// as tarefas da meta de que é dono. Alterar os dados da própria meta continua exigindo edição, exceto
// para o dono da meta.
@Service
public class TaskAccessService {
    public static final String TABLE_REFERENCE = "tasks";

    final AccessControlService accessControl;

    public TaskAccessService(AccessControlService accessControl) {
        this.accessControl = accessControl;
    }

    @Transactional(readOnly = true)
    public CategoryAccess access() {
        return accessControl.forNativeTable(TABLE_REFERENCE);
    }

    public User requireUser() {
        return accessControl.requireUser();
    }

    public void requireRead() {
        access().requireRead();
    }

    public User requireCreate() {
        access().requireCreate();
        return accessControl.requireUser();
    }

    public User requireUpdate() {
        access().requireUpdate();
        return accessControl.requireUser();
    }

    public void requireDelete() {
        access().requireDelete();
    }

    // Edição na categoria, ou leitura + dono da meta
    @Transactional(readOnly = true)
    public User requireManage(TaskGoal goal) {
        CategoryAccess access = access().requireRead();
        User user = accessControl.requireUser();
        if (!access.canUpdate() && !isOwner(goal, user)) {
            throw new ForbiddenException("Sem permissão para alterar esta meta: é preciso ter edição na categoria "
                + "ou ser o responsável pela meta");
        }
        return user;
    }

    // Edição na categoria, ou leitura + responsável pela tarefa, pela tarefa-mãe ou dono da meta
    @Transactional(readOnly = true)
    public User requireManage(Task task) {
        CategoryAccess access = access().requireRead();
        User user = accessControl.requireUser();
        if (!access.canUpdate() && !isResponsible(task, user)) {
            throw new ForbiddenException("Sem permissão para alterar esta tarefa: é preciso ter edição na categoria "
                + "ou ser responsável pela tarefa, pela tarefa-mãe ou pela meta");
        }
        return user;
    }

    // Criar tarefa na meta: criação na categoria, ou leitura + dono da meta
    @Transactional(readOnly = true)
    public User requireCreateIn(TaskGoal goal) {
        CategoryAccess access = access().requireRead();
        User user = accessControl.requireUser();
        if (!access.canCreate() && !isOwner(goal, user)) {
            throw new ForbiddenException("Sem permissão para criar tarefas nesta meta: é preciso ter criação na "
                + "categoria ou ser o responsável pela meta");
        }
        return user;
    }

    // Criar subtarefa: criação na categoria, ou leitura + responsável pela tarefa-mãe ou dono da meta
    @Transactional(readOnly = true)
    public User requireCreateSubtask(Task parent) {
        CategoryAccess access = access().requireRead();
        User user = accessControl.requireUser();
        if (!access.canCreate() && !isResponsible(parent, user)) {
            throw new ForbiddenException("Sem permissão para criar subtarefas nesta tarefa: é preciso ter criação "
                + "na categoria ou ser responsável pela tarefa ou pela meta");
        }
        return user;
    }

    public static boolean isOwner(TaskGoal goal, User user) {
        return goal != null && goal.getOwner() != null && Objects.equals(goal.getOwner().getId(), user.getId());
    }

    public static boolean isResponsible(Task task, User user) {
        if (task.getResponsibleUser() != null && Objects.equals(task.getResponsibleUser().getId(), user.getId())) {
            return true;
        }
        Task parent = task.getParent();
        if (parent != null && parent.getResponsibleUser() != null
                && Objects.equals(parent.getResponsibleUser().getId(), user.getId())) {
            return true;
        }
        return isOwner(task.getGoal(), user);
    }
}
