import { useEffect } from "react";
import { Segmented, Tooltip } from "antd";
import { useFilters, type TaskScope } from "@/store/filters";
import { useResults, useTasks } from "@/data/queries";
import { commonTaskIds } from "@/lib/stats";
import { useT } from "@/i18n/LanguageProvider";

export function TaskScopeSwitcher() {
  const t = useT();
  const { data: resultsData } = useResults();
  const { data: tasksData } = useTasks();
  const taskScope = useFilters((s) => s.taskScope);
  const commonCount = useFilters((s) => s.commonTaskIds.length);
  const setTaskScope = useFilters((s) => s.setTaskScope);
  const setCommonTaskIds = useFilters((s) => s.setCommonTaskIds);

  // The common set grows on its own as tasks are run on most models.
  useEffect(() => {
    if (!resultsData || !tasksData) return;
    setCommonTaskIds(commonTaskIds(resultsData.results, tasksData.tasks));
  }, [resultsData, tasksData, setCommonTaskIds]);

  return (
    <Tooltip title={t("layout.taskScopeHint", { count: commonCount })} placement="bottom">
      <Segmented
        className="header-segmented"
        size="small"
        aria-label={t("layout.taskScopeHint", { count: commonCount })}
        value={taskScope}
        onChange={(next) => setTaskScope(next as TaskScope)}
        options={[
          { label: t("layout.taskScopeAll"), value: "all" },
          { label: t("layout.taskScopeCommon"), value: "common" },
        ]}
      />
    </Tooltip>
  );
}
