import { Collapse, Space, Tag, Typography } from "antd";
import { useT } from "@/i18n/LanguageProvider";
import type { ChecksSummary } from "@/schema/results";

const { Text } = Typography;

interface ChecksBreakdownProps {
  checks: ChecksSummary | undefined;
}

// What the automated behaviour checks measured on one artifact: the count at a glance and
// every check with the reason it failed one click away, failures first.
export function ChecksBreakdown({ checks }: ChecksBreakdownProps) {
  const t = useT();
  if (!checks || checks.total === 0) return null;
  const color = checks.passed === checks.total ? "green" : checks.passed === 0 ? "red" : "orange";
  const items = [...checks.items].sort((a, b) => Number(a.ok) - Number(b.ok));

  return (
    <div>
      <Space wrap>
        <Text strong>{t("resultView.behaviourChecks")}</Text>
        <Tag color={color}>{t("resultView.checksPassed", { passed: checks.passed, total: checks.total })}</Tag>
      </Space>
      <Collapse
        ghost
        size="small"
        items={[
          {
            key: "checks",
            label: t("resultView.showChecks"),
            children: items.map((item) => (
              <div key={item.id} style={{ fontSize: 12, marginBottom: 4 }}>
                <Tag color={item.ok ? "green" : "red"}>{t(item.ok ? "resultView.checkOk" : "resultView.checkFailed")}</Tag>
                <Text>{item.name}</Text>
                {item.note && (
                  <Text type="secondary" style={{ display: "block", overflowWrap: "anywhere" }}>
                    {item.note}
                  </Text>
                )}
              </div>
            )),
          },
        ]}
      />
    </div>
  );
}
