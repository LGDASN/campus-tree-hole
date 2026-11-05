package com.campus.treehole.service.impl;

import com.campus.treehole.dto.response.ReportReasonResponse;
import com.campus.treehole.enums.ReportReason;
import com.campus.treehole.service.ReportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 举报服务实现（《接口文档.md》3.6）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportServiceImpl implements ReportService {

    @Override
    public List<ReportReasonResponse> listReasons() {
        // ⭐⭐ 排序：按默认优先级从高到低（urgent → high → medium → low）
        //
        // ⚠️ 这与《接口文档.md》3.6.1 示例里的顺序**不完全相同**，是有意为之：
        //    示例是"手写的一个合理顺序"，而**按优先级分组**才是可维护的规则 ——
        //    ① 将来把某个理由从 high 提到 urgent 时，顺序自动跟着变，不需要改代码；
        //    ② 用户打开弹窗第一眼看到的就是最高危的三类（霸凌 / 自伤 / 隐私 / 涉政），
        //       这正符合「priority 一并返回是为了引导用户选对理由」的设计目的。
        //    同级内保持枚举声明顺序（稳定，便于测试与前端缓存）。
        ReportReason[] all = ReportReason.values();
        List<ReportReason> sorted = new ArrayList<>(Arrays.asList(all));
        sorted.sort(Comparator
                .comparingInt((ReportReason r) -> r.getDefaultPriority().getWeight()).reversed()
                .thenComparingInt(Enum::ordinal));

        List<ReportReasonResponse> list = new ArrayList<>(sorted.size());
        for (ReportReason r : sorted) {
            ReportReasonResponse item = new ReportReasonResponse();
            item.setCode(r.getCode());
            item.setName(r.getLabel());
            item.setPriority(r.getDefaultPriority().getCode());
            // ⭐ self_harm 会触发危机干预：不限制内容、展示心理援助资源（FR-COMP-008）
            item.setCrisisIntervention(r.triggersCrisisIntervention());
            list.add(item);
        }
        return list;
    }
}
