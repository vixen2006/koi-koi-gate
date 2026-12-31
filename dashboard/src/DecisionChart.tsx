import {
  Cell,
  Legend,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
} from "recharts";
import { verdictColors, verdicts, type DecisionVerdict } from "./dashboardData";

interface DecisionChartProps {
  counts: Record<DecisionVerdict, number>;
}

export default function DecisionChart({ counts }: DecisionChartProps) {
  const chartData = verdicts.map((verdict) => ({
    name: verdict,
    value: counts[verdict],
  }));

  return (
    <div className="chart-wrap">
      <ResponsiveContainer width="100%" height="100%">
        <PieChart>
          <Pie
            data={chartData}
            dataKey="value"
            nameKey="name"
            innerRadius={66}
            outerRadius={98}
            paddingAngle={3}
            stroke="none"
          >
            {chartData.map((entry) => (
              <Cell key={entry.name} fill={verdictColors[entry.name]} />
            ))}
          </Pie>
          <Tooltip formatter={(value) => [Number(value).toLocaleString(), "Decisions"]} />
          <Legend verticalAlign="bottom" height={34} />
        </PieChart>
      </ResponsiveContainer>
      {Object.values(counts).every((count) => count === 0) && (
        <span className="chart-empty">No decisions yet</span>
      )}
    </div>
  );
}
