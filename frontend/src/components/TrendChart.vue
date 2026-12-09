<script setup lang="ts">
import {
  CategoryScale,
  Chart as ChartJS,
  LinearScale,
  LineElement,
  PointElement,
  Tooltip,
  type ChartData,
  type ChartOptions,
} from 'chart.js'
import { computed } from 'vue'
import { Line } from 'vue-chartjs'

ChartJS.register(CategoryScale, LinearScale, LineElement, PointElement, Tooltip)

/** 선 하나짜리 추이 차트. 단위가 다른 값은 축을 겹치지 않고 차트를 나눈다 */
const props = defineProps<{
  labels: string[]
  /** null이면 선을 끊는다 */
  values: (number | null)[]
  /** 화면 낭독기용 설명 */
  label: string
  format: (value: number) => string
  /** 툴팁에 덧붙일 말 (예: 등급) */
  note?: (index: number) => string
  fromZero?: boolean
  step?: number
}>()

// 캔버스는 CSS 변수를 못 읽어서 값을 꺼내 넘긴다
const css = getComputedStyle(document.documentElement)
const color = (name: string) => css.getPropertyValue(name).trim()
const line = color('--color-primary')
const muted = color('--color-text-muted')
const grid = color('--color-border')
const surface = color('--color-surface')

const data = computed<ChartData<'line', (number | null)[]>>(() => ({
  labels: props.labels,
  datasets: [
    {
      data: props.values,
      borderColor: line,
      backgroundColor: line,
      borderWidth: 2,
      pointRadius: props.values.length > 40 ? 0 : 4,
      pointHoverRadius: 5,
      pointBorderColor: surface,
      pointBorderWidth: 2,
    },
  ],
}))

const options = computed<ChartOptions<'line'>>(() => ({
  responsive: true,
  maintainAspectRatio: false,
  animation: false,
  interaction: { mode: 'index', intersect: false },
  scales: {
    x: {
      grid: { display: false },
      border: { color: grid },
      ticks: { color: muted, maxTicksLimit: 6, maxRotation: 0, autoSkipPadding: 12 },
    },
    y: {
      beginAtZero: props.fromZero,
      grid: { color: grid },
      border: { display: false },
      ticks: {
        color: muted,
        maxTicksLimit: 6,
        stepSize: props.step,
        callback: (value) => props.format(Number(value)),
      },
    },
  },
  plugins: {
    tooltip: {
      displayColors: false,
      callbacks: {
        label: (item) =>
          [props.format(Number(item.parsed.y)), props.note?.(item.dataIndex)]
            .filter(Boolean)
            .join(' · '),
      },
    },
  },
}))
</script>

<template>
  <div class="chart">
    <Line :data="data" :options="options" role="img" :aria-label="label" />
  </div>
</template>

<style scoped>
.chart {
  position: relative;
  height: 200px;
}
</style>
