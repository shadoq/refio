import { useMemo, useEffect } from "react";
import {
  Typography,
  Card,
  Col,
  Row,
  Select,
  Tag,
  Table,
  Space,
  Empty,
  Spin,
} from "antd";
import type { ColumnsType } from "antd/es/table";
import { useSearchParams } from "react-router-dom";
import { useTasks } from "@/data/queries";
import { useResults } from "@/data/queries";
import { useFilters, applyFilters, inTaskScope } from "@/store/filters";
import { COMPARE_SELECT_PARAM, useCompareSelection } from "@/store/compareSelection";
import { RadarCompare } from "@/components/charts/RadarCompare";
import { JudgeRadarCompare } from "@/components/charts/JudgeRadarCompare";
import { MetricRadarCompare } from "@/components/charts/MetricRadarCompare";
import { TaskRadarCompare } from "@/components/charts/TaskRadarCompare";
import { normalizeScore, visibleTasks } from "@/lib/stats";
import { aggregateJudgeScores, JUDGE_EXCLUDED_CRITERIA } from "@/lib/judge/scoring";
import { useT } from "@/i18n/LanguageProvider";

const { Title, Text } = Typography;

const MAX_MODELS = 6;

const COLORS = [
  "var(--accent-2)",
  "var(--accent)",
  "var(--accent-3)",
  "#9b8cff",
  "#ffd166",
  "#4dd4ac",
];

interface CompareRow {
  criterionId: string;
  criterionName: string;
  scores: Record<string, number | null>; // modelId → avg normalized score
}

export default function Compare() {
  const t = useT();
  const [searchParams, setSearchParams] = useSearchParams();
  const filters = useFilters();
  const compare = useCompareSelection();
  const { data: tasksData, isLoading: tasksLoading } = useTasks();
  const { data: resultsData, isLoading: resultsLoading } = useResults();

  // Sync URL ?select= → Zustand on mount
  useEffect(() => {
    const param = searchParams.get(COMPARE_SELECT_PARAM);
    if (param) {
      const ids = param.split(",").filter(Boolean);
      compare.setModels(ids);
    }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Sync Zustand → URL whenever selection changes
  useEffect(() => {
    setSearchParams(
      (prev) => {
        const next = new URLSearchParams(prev);
        if (compare.modelIds.length > 0) {
          next.set(COMPARE_SELECT_PARAM, compare.modelIds.join(","));
        } else {
          next.delete(COMPARE_SELECT_PARAM);
        }
        return next;
      },
      { replace: true },
    );
  }, [compare.modelIds, setSearchParams]);

  const filteredResults = useMemo(() => {
    if (!resultsData) return [];
    return applyFilters(resultsData.results, filters);
  }, [resultsData, filters]);

  // Local viability needs the cloud runs as its yardstick; the radar drops them itself.
  const metricRadarResults = useMemo(() => {
    if (!resultsData) return [];
    return applyFilters(resultsData.results, { ...filters, localOnly: false });
  }, [resultsData, filters]);

  // Which track the compared numbers were produced by.
  const harnessLabel = useMemo(() => {
    const byId = new Map((resultsData?.harnesses ?? []).map((h) => [h.id, h.name]));
    return filters.harnessIds.map((id) => byId.get(id) ?? id).join(", ") || t("compare.harnessAll");
  }, [resultsData, filters.harnessIds, t]);

  const modelOptions = useMemo(
    () =>
      (resultsData?.models ?? []).map((m) => ({
        label: m.name,
        value: m.id,
      })),
    [resultsData],
  );

  const modelNames = useMemo(
    () => Object.fromEntries((resultsData?.models ?? []).map((m) => [m.id, m.name])),
    [resultsData],
  );

  // Build comparison table: rows = criteria, cols = selected models
  const comparisonRows = useMemo(() => {
    if (!tasksData || compare.modelIds.length === 0) return [];
    const criteria = tasksData.coreCriteria;

    return criteria.map((criterion): CompareRow => {
      const scores: Record<string, number | null> = {};
      for (const modelId of compare.modelIds) {
        const modelResults = filteredResults.filter((r) => r.modelId === modelId);
        const vals = modelResults
          .map((r) => {
            const s = r.scores.find((sc) => sc.criterionId === criterion.id);
            return s ? normalizeScore(s.value, criterion.scale.values) : null;
          })
          .filter((v): v is number => v !== null);
        scores[modelId] = vals.length > 0 ? vals.reduce((a, b) => a + b, 0) / vals.length : null;
      }
      return { criterionId: criterion.id, criterionName: criterion.name, scores };
    });
  }, [tasksData, filteredResults, compare.modelIds]);

  // Strong-judge score per criterion: mirrors the human table above but uses the
  // per-result judge aggregate (median across judges). Task-agnostic summary over
  // core (minus judge-excluded) + global judge-only criteria.
  const judgeCriteria = useMemo(() => {
    if (!tasksData) return [];
    return [...tasksData.coreCriteria, ...tasksData.judgeCriteria].filter(
      (c) => !JUDGE_EXCLUDED_CRITERIA.includes(c.id),
    );
  }, [tasksData]);

  const judgeComparisonRows = useMemo(() => {
    if (!tasksData || compare.modelIds.length === 0) return [];
    return judgeCriteria.map((criterion): CompareRow => {
      const scores: Record<string, number | null> = {};
      for (const modelId of compare.modelIds) {
        const modelResults = filteredResults.filter((r) => r.modelId === modelId);
        const vals: number[] = [];
        for (const r of modelResults) {
          const sets = (r.judgeScores ?? []).filter((s) => s.error == null);
          if (sets.length === 0) continue;
          const value = aggregateJudgeScores(sets)[criterion.id];
          if (value !== undefined) vals.push(normalizeScore(value, criterion.scale.values));
        }
        scores[modelId] = vals.length > 0 ? vals.reduce((a, b) => a + b, 0) / vals.length : null;
      }
      return { criterionId: criterion.id, criterionName: criterion.name, scores };
    });
  }, [tasksData, judgeCriteria, filteredResults, compare.modelIds]);

  const hasJudgeScores = useMemo(
    () => judgeComparisonRows.some((row) => Object.values(row.scores).some((v) => v != null)),
    [judgeComparisonRows],
  );

  // Per-task breakdown: for each task, show scores per model
  const taskBreakdown = useMemo(() => {
    if (!tasksData || compare.modelIds.length === 0) return [];
    return visibleTasks(tasksData.tasks)
      .filter((task) => inTaskScope(task.id, filters))
      .map((task) => {
      const taskResults = filteredResults.filter((r) => r.taskId === task.id);
      const modelScores: Record<string, number | null> = {};
      for (const modelId of compare.modelIds) {
        const mr = taskResults.filter((r) => r.modelId === modelId);
        if (mr.length === 0) {
          modelScores[modelId] = null;
        } else {
          const scores = mr.map((r) => {
            const normalized = r.scores
              .map((s) => {
                const c = tasksData.coreCriteria.find((cc) => cc.id === s.criterionId)
                  ?? task.extraCriteria.find((ec) => ec.id === s.criterionId);
                return c ? normalizeScore(s.value, c.scale.values) : null;
              })
              .filter((v): v is number => v !== null);
            return normalized.length > 0 ? normalized.reduce((a, b) => a + b, 0) / normalized.length : 0;
          });
          modelScores[modelId] = scores.reduce((a, b) => a + b, 0) / scores.length;
        }
      }
      return { taskId: task.id, taskName: task.name, modelScores };
    }).filter((row) => Object.values(row.modelScores).some((v) => v !== null));
  }, [tasksData, filteredResults, compare.modelIds, filters]);

  // Comparison table columns
  const comparisonColumns: ColumnsType<CompareRow> = [
    { title: t("compare.colCriterion"), dataIndex: "criterionName", key: "crit", width: 180 },
    ...compare.modelIds.map((modelId, idx) => ({
      title: <Tag color={COLORS[idx % COLORS.length]}>{modelNames[modelId] ?? modelId}</Tag>,
      key: modelId,
      width: 120,
      render: (_: unknown, row: CompareRow) => {
        const score = row.scores[modelId];
        if (score == null) return "-";
        // Find the winner for this row
        const values = compare.modelIds.map((mid) => row.scores[mid] ?? -1);
        const maxVal = Math.max(...values);
        const isWinner = score === maxVal && score > 0;
        return (
          <span style={{ color: isWinner ? "var(--accent)" : undefined, fontWeight: isWinner ? 700 : 400 }}>
            {(score * 100).toFixed(1)}%
          </span>
        );
      },
    })),
  ];

  if (tasksLoading || resultsLoading) {
    return (
      <div style={{ display: "flex", justifyContent: "center", padding: 80 }}>
        <Spin size="large" />
      </div>
    );
  }

  return (
    <div>
      <Title level={2}>{t("compare.title")}</Title>
      {/* These numbers come from whatever the harness filter is set to. Saying which
          track they are avoids reading a Claude Code run as if Refio had produced it. */}
      <Text type="secondary" style={{ display: "block", marginBottom: 16 }}>
        {t("compare.harness", { harness: harnessLabel })}
      </Text>

      <Card style={{ marginBottom: 24 }}>
        <Space direction="vertical" style={{ width: "100%" }}>
          <Text>{t("compare.selectPrompt", { max: MAX_MODELS })}</Text>
          <Select
            mode="multiple"
            style={{ width: "100%" }}
            options={modelOptions}
            value={compare.modelIds}
            onChange={(ids: string[]) => compare.setModels(ids.slice(0, MAX_MODELS))}
            placeholder={t("compare.selectPlaceholder")}
            showSearch
          />
        </Space>
      </Card>

      {compare.modelIds.length === 0 ? (
        <Empty description={t("compare.empty")} />
      ) : (
        <>
          {hasJudgeScores ? (
            // Human and judge radars side by side for easy comparison on wide screens.
            <Row gutter={[24, 24]} style={{ marginBottom: 24 }}>
              <Col xs={24} xl={12}>
                <Card title={t("compare.radarAvgScore")} style={{ height: "100%" }}>
                  <RadarCompare
                    results={filteredResults}
                    selectedModelIds={compare.modelIds}
                    tasksFile={tasksData!}
                    modelNames={modelNames}
                  />
                </Card>
              </Col>
              <Col xs={24} xl={12}>
                <Card
                  title={t("compare.radarJudgeScore")}
                  style={{ height: "100%" }}
                  extra={<Text type="secondary">{t("compare.judgeAggregate")}</Text>}
                >
                  <JudgeRadarCompare
                    results={filteredResults}
                    selectedModelIds={compare.modelIds}
                    tasksFile={tasksData!}
                    modelNames={modelNames}
                  />
                </Card>
              </Col>
            </Row>
          ) : (
            <Card title={t("compare.radarAvgScore")} style={{ marginBottom: 24 }}>
              <RadarCompare
                results={filteredResults}
                selectedModelIds={compare.modelIds}
                tasksFile={tasksData!}
                modelNames={modelNames}
              />
            </Card>
          )}

          <Row gutter={[24, 24]} style={{ marginBottom: 24 }}>
            <Col xs={24} xl={12}>
              <Card title={t("compare.radarMetrics")} style={{ height: "100%" }}>
                <MetricRadarCompare
                  results={metricRadarResults}
                  selectedModelIds={compare.modelIds}
                  tasksFile={tasksData!}
                  resultsFile={resultsData!}
                  modelNames={modelNames}
                />
              </Card>
            </Col>
            <Col xs={24} xl={12}>
              <Card title={t("compare.radarTasks")} style={{ height: "100%" }}>
                <TaskRadarCompare
                  results={filteredResults}
                  selectedModelIds={compare.modelIds}
                  tasksFile={tasksData!}
                  modelNames={modelNames}
                />
              </Card>
            </Col>
          </Row>

          <Card title={t("compare.scoreByCriterion")} style={{ marginBottom: 24 }}>
            <Table<CompareRow>
              columns={comparisonColumns}
              dataSource={comparisonRows}
              rowKey="criterionId"
              pagination={false}
              size="small"
            />
          </Card>

          {hasJudgeScores && (
            <Card
              title={t("compare.judgeScoreByCriterion")}
              style={{ marginBottom: 24 }}
              extra={<Text type="secondary">{t("compare.judgeAggregate")}</Text>}
            >
              <Table<CompareRow>
                columns={comparisonColumns}
                dataSource={judgeComparisonRows}
                rowKey="criterionId"
                pagination={false}
                size="small"
              />
            </Card>
          )}

          {taskBreakdown.length > 0 && (
            <Card title={t("compare.perTask")}>
              <Table
                columns={[
                  { title: t("compare.colTask"), dataIndex: "taskName", key: "task", width: 200 },
                  ...compare.modelIds.map((modelId, idx) => ({
                    title: <Tag color={COLORS[idx % COLORS.length]}>{modelNames[modelId] ?? modelId}</Tag>,
                    key: modelId,
                    render: (_: unknown, row: { modelScores: Record<string, number | null> }) => {
                      const score = row.modelScores[modelId];
                      if (score == null) return "-";
                      const values = compare.modelIds.map((mid) => row.modelScores[mid] ?? -1);
                      const maxVal = Math.max(...values);
                      const isWinner = score === maxVal && score > 0;
                      return (
                        <span style={{ color: isWinner ? "var(--accent)" : undefined, fontWeight: isWinner ? 700 : 400 }}>
                          {(score * 100).toFixed(1)}%
                        </span>
                      );
                    },
                  })),
                ]}
                dataSource={taskBreakdown}
                rowKey="taskId"
                pagination={false}
                size="small"
              />
            </Card>
          )}
        </>
      )}
    </div>
  );
}
