<template>
  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <g v-if="name === 'dashboard'">
      <rect x="3" y="3" width="7" height="9" rx="1" />
      <rect x="14" y="3" width="7" height="5" rx="1" />
      <rect x="14" y="12" width="7" height="9" rx="1" />
      <rect x="3" y="16" width="7" height="5" rx="1" />
    </g>
    <path v-else-if="name === 'menu'" d="M4 5h16M4 12h16M4 19h16" />
    <path v-else-if="name === 'knowledge'" d="M4 20.5A2.5 2.5 0 0 1 6.5 18H20V3H6.5A2.5 2.5 0 0 0 4 5.5zM4 20.5A2.5 2.5 0 0 0 6.5 23H20M9 8h6m-6 4h4" />
    <path v-else-if="name === 'collect'" d="M12 3v12m0 0 4-4m-4 4-4-4M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2" />
    <path v-else-if="name === 'chevron'" d="m6 9 6 6 6-6" />
    <g v-else-if="name === 'schedule'">
      <circle cx="12" cy="12" r="9" />
      <path d="M12 7v5l3.5 2" />
    </g>
    <g v-else-if="name === 'sources'">
      <circle cx="12" cy="12" r="9" /><ellipse cx="12" cy="12" rx="3.5" ry="9" /><path d="M3 12h18" />
    </g>
    <path v-else-if="name === 'snapshot'" d="M5 5h14v15H5zM9 5V3h6v2m-6 6h6m-6 4h6" />
    <path v-else-if="name === 'updates'" d="M20 11a8 8 0 0 0-14.9-3M4 4v4h4m-4 5a8 8 0 0 0 14.9 3M20 20v-4h-4" />
    <g v-else-if="name === 'storage'">
      <ellipse cx="12" cy="5" rx="8" ry="3" />
      <path d="M4 5v6c0 1.7 3.6 3 8 3s8-1.3 8-3V5M4 11v6c0 1.7 3.6 3 8 3s8-1.3 8-3v-6" />
    </g>
    <g v-else-if="name === 'users'">
      <circle cx="9" cy="8" r="3.5" />
      <path d="M2.5 20a6.5 6.5 0 0 1 13 0M16 5.5a3.5 3.5 0 0 1 0 6.8M17.5 14.2A6.5 6.5 0 0 1 21.5 20" />
    </g>
    <path v-else-if="name === 'runs'" d="M3 12h4l2.5-6 5 12 2.5-6h4" />
    <path v-else-if="name === 'chat'" d="M21 12a8 8 0 0 1-8 8H4l2-3.5A8 8 0 1 1 21 12z" />
    <path v-else-if="name === 'messages'" d="M4 5h16v11H8l-4 3zM8 9h8m-8 3h5" />
  </svg>
</template>

<script setup>
defineProps({ name: { type: String, required: true } })
</script>
