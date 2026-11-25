<script setup lang="ts">
import { ref } from 'vue'
import brandLogo from '@/shared/assets/jianji-logo.svg'

const paused = ref(false)
</script>

<template>
  <div class="job-story" :class="{ paused }">
    <svg class="stage" viewBox="0 0 360 342" role="img" aria-labelledby="job-story-description" focusable="false">
      <desc id="job-story-description">数据分析岗位要求熟悉 SQL。用分析校园活动报名数据的经历说明这项技能，再把它写进简历，投递前对照岗位复核。</desc>
      <defs>
        <clipPath id="story-folded-page">
          <path d="M0 0H284V199L259 224H0Z" />
        </clipPath>
      </defs>

      <g class="cue vacancy">
        <rect x="41" y="40" width="284" height="116" rx="6" fill="#e2eaf0" stroke="#cddae2" transform="rotate(1 183 98)" />
        <rect x="38" y="36" width="284" height="116" rx="6" class="paper" />
        <g transform="translate(59 52)" class="outline">
          <rect x="1" y="4" width="15" height="11" rx="2" />
          <path d="M5 4V2h7v2 M1 8q7.5 4 15 0 M8.5 9v2" />
        </g>
        <text x="84" y="65" class="caption">招聘岗位</text>
        <text x="58" y="101" class="headline">数据分析实习生</text>
        <text x="59" y="130" class="copy">熟悉</text>
        <text x="125" y="130" class="keyword" text-anchor="middle">SQL</text>
        <path d="M107 136h36" class="cue underline" pathLength="1" />
        <text x="58" y="182" class="cue scene-note subtitle-job">读岗位要求，圈出<tspan class="note-emphasis">关键技能</tspan>。</text>
      </g>

      <!-- The experience card and résumé share one sheet and one line of text. -->
      <g transform="translate(38 176)">
        <g class="cue experience">
          <g clip-path="url(#story-folded-page)">
            <rect class="cue paper sheet-body" x="0.5" y=".5" width="283" height="88" rx="5" />
            <g class="cue resume-details">
              <text x="20" y="39" class="headline">个人简历</text>
              <text x="21" y="64" class="caption">求职意向 · 数据分析实习生</text>
              <path d="M21 79H263" class="rule" />
              <path d="M49 171H234 M49 185H195" class="type-lines" />
            </g>
            <g class="cue project-entry">
              <path d="M21 19v11" class="section-mark" />
              <text x="30" y="29" class="section-title">项目经历</text>
              <circle cx="32" cy="56" r="1.9" fill="#526678" />
              <rect x="67" y="41" width="40" height="23" rx="4" fill="#e2f0f9" />
              <text x="47" y="58" class="copy">用</text>
              <text x="87" y="58" class="keyword" text-anchor="middle">SQL</text>
              <text x="111" y="58" class="copy">分析校园活动报名数据</text>
            </g>
          </g>
          <g class="cue sheet-notes">
            <text x="20" y="118" class="cue scene-note subtitle-match">你在哪个项目里用过 <tspan class="note-sql">SQL</tspan>？</text>
            <text x="20" y="118" class="cue scene-note subtitle-resume">把用 <tspan class="note-sql">SQL</tspan> 做过的事写进简历。</text>
          </g>
        </g>
      </g>
      <path d="M125 138V215" class="cue match-line" pathLength="1" />

      <!-- The lifted corner travels to the wingtip of the existing brand mark. -->
      <g transform="translate(297 244)">
        <path class="cue fold" d="M0 0H25L0 25Z" />
      </g>
      <image class="cue signature" :href="brandLogo" x="65" y="121" width="230" height="79" />
      <text x="180" y="237" text-anchor="middle" class="cue scene-note subtitle-brand">投递前，再对照岗位读一遍简历。</text>

      <!-- The arrow tip sits at the local origin so its motion follows the selected line. -->
      <g class="cue story-pointer" aria-hidden="true" pointer-events="none">
        <circle class="cue pointer-ring" r="9" />
        <path class="pointer-arrow" d="M0 0 4 19l4.1-6.1 5.3 7.1 3-2.3-5.4-7.1 6.7-1.6Z" />
      </g>
      <path class="cue page-turn" d="M-470 -10H0L-62 356H-532Z" fill="#fdfefe" stroke="#d3e0e9" />
    </svg>
    <button class="playback" type="button" :aria-label="paused ? '继续播放求职动画' : '暂停求职动画'" @click="paused = !paused">
      <svg viewBox="0 0 16 16" aria-hidden="true">
        <path v-if="paused" d="M5 3.5 12 8l-7 4.5Z" fill="currentColor" />
        <path v-else d="M5.5 4v8 M10.5 4v8" stroke="currentColor" stroke-width="1.8" />
      </svg>
    </button>
  </div>
</template>

<style scoped>
.job-story {
  position: relative;
  display: grid;
  grid-template-rows: minmax(0, 1fr);
  margin-top: 24px;
  overflow: hidden;
  border-radius: 12px;
  background: linear-gradient(145deg, rgb(221 234 244 / 35%), rgb(237 244 249 / 12%) 62%, rgb(225 237 245 / 25%));
}
.job-story::before {
  content: '';
  position: absolute;
  inset: 0;
  pointer-events: none;
  background: radial-gradient(circle, rgb(130 157 175 / 18%) .7px, transparent 1px) center / 12px 12px;
  mask-image: linear-gradient(to bottom, #0009, #000 55%, transparent 93%);
}
.stage { position: relative; display: block; width: 100%; height: 100%; min-height: 0; font-family: var(--jh-sans); fill: var(--jh-ink); }
.outline, .rule, .type-lines, .underline, .match-line { fill: none; }
.outline { stroke: #526678; stroke-width: 1.4; stroke-linejoin: round; }
.paper { fill: #fff; stroke: #c1cfd8; }
.headline { font: 650 24px var(--jh-serif); }
.caption { font-size: 12px; fill: #53687a; }
.copy { font-size: 14px; }
.keyword { font: 700 16px ui-monospace, monospace; fill: #286b96; }
.section-title { font-size: 13px; font-weight: 650; }
.section-mark { stroke: #42596d; stroke-width: 2; }
.rule { stroke: #d6dfe5; }
.type-lines { stroke: #dde5ea; stroke-width: 3; stroke-linecap: round; }
.underline, .match-line { stroke: #76a7c6; stroke-dasharray: 1; stroke-linecap: round; }
.underline { stroke-width: 2; }
.match-line { stroke-width: 1.25; }
.fold { fill: #c5d4e0; }
.resume-details, .fold, .signature, .page-turn { opacity: 0; }
/* Notes share the coordinate system of the paper they describe. */
.scene-note {
  font: 500 18px "Kaiti SC", STKaiti, KaiTi, var(--jh-serif);
  letter-spacing: .025em;
  fill: #405e72;
  opacity: 0;
}
.note-emphasis { font-weight: 650; fill: #285f89; }
.note-sql { font: 600 16px ui-monospace, monospace; fill: #286b96; }
.subtitle-match { opacity: 1; }
.story-pointer { opacity: 0; }
.pointer-arrow { fill: #316a95; stroke: white; stroke-width: 1.6; stroke-linejoin: round; }
.pointer-ring { fill: none; stroke: #6f9dbb; stroke-width: 1.2; opacity: 0; }
.playback {
  position: absolute;
  right: 18px;
  bottom: 18px;
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 6px;
  border: 1px solid #c9d6df;
  border-radius: 50%;
  color: #52687b;
  background: #f9fbfc;
}
.playback svg { width: 100%; height: 100%; }

@media (prefers-reduced-motion: no-preference) {
  .cue { animation: 11s cubic-bezier(.4, 0, .2, 1) infinite; }
  .paused .cue { animation-play-state: paused; }
  .vacancy { animation-name: vacancy; }
  .underline { animation-name: underline; }
  .experience { animation-name: experience; }
  .match-line { animation-name: connect; }
  .sheet-body { animation-name: grow-sheet; }
  .project-entry { animation-name: move-entry; }
  .resume-details { animation-name: typeset; }
  .fold { animation-name: lift-corner; }
  .signature { animation-name: sign; }
  .page-turn { animation-name: turn; }
  .sheet-notes { animation-name: follow-sheet-edge; }
  .story-pointer { animation-name: guide-pointer; }
  .pointer-ring { animation-name: mark-target; }
  .subtitle-job { animation-name: explain-job; }
  .subtitle-match { animation-name: explain-match; }
  .subtitle-resume { animation-name: explain-resume; }
  .subtitle-brand { animation-name: explain-brand; }
}
@media (prefers-reduced-motion: reduce) {
  .playback { display: none; }
}

/* 0–2.5s vacancy, 2.5–5s match, 5–8s résumé, 8–11s signature and page turn. */
@keyframes explain-job {
  0%, 4%, 100% { opacity: 0; transform: translateX(14px); }
  11%, 22% { opacity: 1; transform: none; }
  27%, 99% { opacity: 0; transform: translateY(-5px); }
}
@keyframes explain-match {
  0%, 25%, 100% { opacity: 0; transform: translateY(8px); }
  32%, 45% { opacity: 1; transform: none; }
  49%, 99% { opacity: 0; transform: translateY(-5px); }
}
@keyframes follow-sheet-edge {
  0%, 46%, 100% { transform: none; }
  57%, 99% { transform: translateY(136px); }
}
@keyframes explain-resume {
  0%, 49%, 100% { opacity: 0; transform: translate(-10px, 5px); }
  58%, 74% { opacity: 1; transform: none; }
  79%, 99% { opacity: 0; transform: translateY(-5px); }
}
@keyframes explain-brand {
  0%, 83%, 100% { opacity: 0; transform: translateY(8px); }
  89%, 96% { opacity: 1; transform: none; }
}

/* First underline, matched skill, résumé line, then the lifted corner. */
@keyframes guide-pointer {
  0%, 4%, 100% { opacity: 0; transform: translate(279px, 224px) rotate(8deg); }
  9% { opacity: 1; }
  16%, 22% { opacity: 1; transform: translate(144px, 197px); }
  30% { transform: translate(144px, 138px); }
  34% { transform: translate(150px, 163px) rotate(-44deg); }
  39%, 46% { transform: translate(143px, 215px) rotate(-96deg); }
  57% { transform: translate(143px, 168px) rotate(-96deg); }
  64%, 72% { transform: translate(280px, 163px) rotate(-96deg); }
  75% { transform: translate(308px, 202px) rotate(-75deg); }
  79% { opacity: 1; transform: translate(305px, 245px) rotate(-60deg); }
  83%, 99% { opacity: 0; transform: translate(299px, 237px) rotate(-60deg); }
}
@keyframes mark-target {
  0%, 15%, 38%, 63%, 100% { opacity: 0; transform: scale(.35); }
  16%, 39%, 64% { opacity: .65; transform: scale(.45); }
  21%, 44%, 69% { opacity: 0; transform: scale(1.25); }
}
@keyframes vacancy {
  0%, 100% { transform: translate(115px, 59px) rotate(4deg); opacity: 0; }
  8%, 22% { transform: translateY(59px); opacity: 1; }
  30%, 46% { transform: none; opacity: 1; }
  55%, 99% { transform: translateY(-116px); opacity: 0; }
}
@keyframes underline {
  0%, 8%, 100% { stroke-dashoffset: 1; }
  17%, 99% { stroke-dashoffset: 0; }
}
@keyframes experience {
  0%, 21%, 100% { transform: translateY(40px); opacity: 0; }
  31%, 46% { transform: none; opacity: 1; }
  57%, 76% { transform: translateY(-131px); opacity: 1; }
  82%, 99% { transform: translate(8px, -126px); opacity: 0; }
}
@keyframes connect {
  0%, 30%, 100% { stroke-dashoffset: 1; opacity: 0; }
  36%, 45% { stroke-dashoffset: 0; opacity: 1; }
  49%, 99% { stroke-dashoffset: 0; opacity: 0; }
}
@keyframes grow-sheet {
  0%, 46%, 100% { height: 88px; }
  57%, 99% { height: 224px; }
}
@keyframes move-entry {
  0%, 46%, 100% { transform: none; }
  57%, 99% { transform: translateY(84px); }
}
@keyframes typeset {
  0%, 50%, 100% { opacity: 0; }
  59%, 99% { opacity: 1; }
}
@keyframes lift-corner {
  0%, 70%, 100% { opacity: 0; transform: translate(25px, 25px) scale(0); }
  75%, 77% { opacity: 1; transform: none; }
  83% { opacity: 1; transform: translate(-135px, -78px) rotate(24deg) scale(1.2, .7); fill: #7598af; }
  87%, 99% { opacity: 0; transform: translate(-232px, -123px) rotate(22deg) scale(.9, .2); fill: #20364a; }
}
@keyframes sign {
  0%, 84%, 100% { opacity: 0; clip-path: inset(0 100% 0 0); }
  90%, 99% { opacity: 1; clip-path: inset(0); }
}
@keyframes turn {
  0%, 100% { opacity: 1; transform: translateX(435px); }
  6% { opacity: 1; transform: translateX(905px); }
  7%, 91% { opacity: 0; transform: translateX(0); }
  94% { opacity: 1; transform: translateX(0); }
}
</style>
