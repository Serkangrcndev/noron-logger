import {
  Area, AreaChart, Bar, BarChart, CartesianGrid, ResponsiveContainer,
  Tooltip, XAxis, YAxis,
} from 'recharts'
import type { LogItem, MetricPoint } from '../lib/api'

export function PerformanceTrendChart({ points }: { points: MetricPoint[] }) {
  const data = points.map((point) => ({ ...point, time: formatTime(point.recordedAt) }))
  return (
    <ResponsiveContainer width="100%" height="100%">
      <AreaChart data={data} margin={{ top: 8, right: 4, bottom: 0, left: -18 }}>
        <defs>
          <linearGradient id="cpuFill" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stopColor="#8ea8bf" stopOpacity={0.18} /><stop offset="100%" stopColor="#8ea8bf" stopOpacity={0} /></linearGradient>
          <linearGradient id="memoryFill" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stopColor="#c4a873" stopOpacity={0.14} /><stop offset="100%" stopColor="#c4a873" stopOpacity={0} /></linearGradient>
        </defs>
        <CartesianGrid stroke="#34414d" strokeDasharray="3 4" vertical={false} />
        <XAxis dataKey="time" tick={{ fill: '#98a5b2', fontSize: 10 }} axisLine={false} tickLine={false} minTickGap={24} />
        <YAxis domain={[0, 100]} ticks={[0, 25, 50, 75, 100]} tickFormatter={(value: number) => `${value}%`} tick={{ fill: '#98a5b2', fontSize: 10 }} axisLine={false} tickLine={false} />
        <Tooltip content={<ChartTooltip />} />
        <Area type="monotone" dataKey="cpuUsage" name="CPU" stroke="#8ea8bf" strokeWidth={2} fill="url(#cpuFill)" connectNulls />
        <Area type="monotone" dataKey="memoryUsage" name="Bellek" stroke="#c4a873" strokeWidth={2} fill="url(#memoryFill)" connectNulls />
        <Area type="monotone" dataKey="diskUsage" name="Disk" stroke="#91aa96" strokeWidth={1.8} fill="transparent" connectNulls />
      </AreaChart>
    </ResponsiveContainer>
  )
}

export function LogDistributionChart({ logs }: { logs: LogItem[] }) {
  const minuteGroups = new Map<string, { minute: string; errors: number; other: number }>()
  for (const log of logs) {
    const minute = formatTime(log.timestamp)
    const group = minuteGroups.get(minute) ?? { minute, errors: 0, other: 0 }
    if (log.level === 'ERROR' || log.level === 'FATAL') group.errors += 1
    else group.other += 1
    minuteGroups.set(minute, group)
  }
  const data = [...minuteGroups.values()].reverse()
  return (
    <ResponsiveContainer width="100%" height="100%">
      <BarChart data={data} margin={{ top: 10, right: 2, bottom: 0, left: -18 }}>
        <CartesianGrid stroke="#34414d" strokeDasharray="3 4" vertical={false} />
        <XAxis dataKey="minute" tick={{ fill: '#98a5b2', fontSize: 9 }} axisLine={false} tickLine={false} minTickGap={20} />
        <YAxis allowDecimals={false} tick={{ fill: '#98a5b2', fontSize: 10 }} axisLine={false} tickLine={false} />
        <Tooltip content={<ChartTooltip />} />
        <Bar dataKey="other" name="Diğer" stackId="a" fill="#8ea8bf" radius={[2, 2, 0, 0]} />
        <Bar dataKey="errors" name="Hata" stackId="a" fill="#c77f83" radius={[2, 2, 0, 0]} />
      </BarChart>
    </ResponsiveContainer>
  )
}

export function ReportTrendChart({ points }: { points: MetricPoint[] }) {
  return (
    <ResponsiveContainer width="100%" height="100%">
      <AreaChart data={points}>
        <CartesianGrid stroke="#34414d" strokeDasharray="3 4" vertical={false} />
        <XAxis dataKey="recordedAt" tickFormatter={formatTime} tick={{ fill: '#98a5b2', fontSize: 10 }} axisLine={false} tickLine={false} />
        <YAxis domain={[0, 100]} tickFormatter={(value: number) => `${value}%`} tick={{ fill: '#98a5b2', fontSize: 10 }} axisLine={false} tickLine={false} />
        <Tooltip content={<ChartTooltip />} />
        <Area type="monotone" dataKey="cpuUsage" name="CPU" stroke="#8ea8bf" fill="#8ea8bf" fillOpacity={0.1} />
        <Area type="monotone" dataKey="memoryUsage" name="Bellek" stroke="#c4a873" fill="#c4a873" fillOpacity={0.08} />
      </AreaChart>
    </ResponsiveContainer>
  )
}

function ChartTooltip({ active, payload, label }: { active?: boolean; payload?: Array<{ name?: string; value?: number | string; color?: string }>; label?: string }) {
  if (!active || !payload?.length) return null
  return <div className="chart-tooltip"><strong>{label}</strong>{payload.map((item, index) => <span key={`${item.name}-${index}`}><i style={{ background: item.color }} />{item.name}: {typeof item.value === 'number' && item.name?.toLowerCase() !== 'hata' && item.name?.toLowerCase() !== 'diğer' ? `${item.value.toFixed(1)}%` : item.value}</span>)}</div>
}

function formatTime(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : new Intl.DateTimeFormat('tr-TR', { hour: '2-digit', minute: '2-digit' }).format(date)
}
