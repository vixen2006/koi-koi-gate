import {
  CartesianGrid,
  Legend,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import {
  verdictColors,
  verdicts,
  type DashboardTimeRange,
  type DecisionTrendPoint,
} from "./dashboardData";

interface DecisionTrendChartProps {
  points: DecisionTrendPoint[];
  range: DashboardTimeRange;
}

export default function DecisionTrendChart({ points, range }: DecisionTrendChartProps) {
  const chartData = points.map((point) => ({
    time: new Date(point.bucketStart).toLocaleString(undefined, range === "LAST_24_HOURS"
      ? { hour: "2-digit", minute: "2-digit" }
      : { month: "short", day: "numeric" }),
    ...point.verdictCounts,
  }));

  return (
    <div className="trend-chart-wrap">
      {chartData.length === 0 ? (
        <span className="chart-empty">No decisions yet</span>
      ) : (
        <ResponsiveContainer width="100%" height="100%">
          <LineChart data={chartData} margin={{ top: 8, right: 12, bottom: 0, left: -18 }}>
            <CartesianGrid stroke="#edf1ed" vertical={false} />
            <XAxis dataKey="time" tick={{ fill: "#89958f", fontSize: 10 }} tickLine={false} axisLine={false} />
            <YAxis allowDecimals={false} tick={{ fill: "#89958f", fontSize: 10 }} tickLine={false} axisLine={false} />
            <Tooltip />
            <Legend verticalAlign="bottom" height={34} />
            {verdicts.map((verdict) => (
              <Line
                key={verdict}
                type="monotone"
                dataKey={verdict}
                stroke={verdictColors[verdict]}
                strokeWidth={2}
                dot={false}
                activeDot={{ r: 4 }}
              />
            ))}
          </LineChart>
        </ResponsiveContainer>
      )}
    </div>
  );
}
