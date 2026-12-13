<template>
  <header class="campus-masthead">
    <div class="intro">
      <h1>校园博客</h1>
      <p>从课堂笔记到社团见闻，读读同学们的分享。</p>
      <div class="entry-links">
        <router-link to="/post-edit">写文章</router-link>
        <router-link to="/circle">逛校友圈<span aria-hidden="true"> →</span></router-link>
      </div>
    </div>
    <svg
      class="campus-scene"
      viewBox="0 0 650 230"
      preserveAspectRatio="xMaxYMax meet"
      aria-hidden="true"
    >
      <defs>
        <linearGradient id="sky" x1="0" x2="1">
          <stop stop-color="#a6c9ff" stop-opacity="0" />
          <stop offset="1" stop-color="#a6c9ff" stop-opacity=".54" />
        </linearGradient>
        <pattern
          id="campus-windows"
          x="0"
          y="0"
          width="22"
          height="23"
          patternUnits="userSpaceOnUse"
        >
          <rect x="7" y="3" width="9" height="15" rx="2" fill="#416b9b" />
        </pattern>
        <g id="campus-pine">
          <path d="M-12 0 -6-14H-9L0-41 10-14H6L13 0Z" />
          <path stroke="currentColor" stroke-width="2" d="M0-21V7" />
        </g>
      </defs>
      <rect width="650" height="230" fill="url(#sky)" />
      <circle cx="481" cy="67" r="47" fill="#ffd697" />
      <circle cx="481" cy="67" r="59" fill="none" stroke="#fff8e9" stroke-width="1.3" />
      <path
        fill="#fff"
        opacity=".64"
        d="M69 73q14-14 32-6 13-27 38-8 22-7 37 14zm459-26q8-11 25-8 20-27 38-2 16-1 23 10z"
      />
      <path
        d="m211 44q8 0 11 6 4-8 11-8m-45-7q6-1 9 5 2-6 8-7m21 30q5-1 9 4 3-6 8-6"
        fill="none"
        stroke="#486c99"
        stroke-width="1.8"
        stroke-linecap="round"
      />
      <path d="M10 193Q100 120 165 143L300 97 402 143 546 91 650 134V230H10Z" fill="#a5c3ed" />
      <path d="M0 214Q122 146 253 169T425 146Q551 81 650 120V230H0Z" fill="#779dd1" />
      <path d="M127 175V123H202V104H433V122H505V188Z" fill="#f5f0df" />
      <path d="M121 123H207V104H432V122H509" fill="none" stroke="#305179" stroke-width="7" />
      <path
        d="M135 129H201V175H135ZM213 111H422V178H213ZM438 129H500V175H438Z"
        fill="url(#campus-windows)"
      />
      <path d="M288 176V58H348V176Z" fill="#fff6e2" />
      <path d="M333 176V58H348V176Z" fill="#d8d4c4" />
      <path d="M281 58L318 27 355 58Z" fill="#315883" />
      <path d="M318 27V10" stroke="#315883" stroke-width="2" />
      <circle cx="316" cy="82" r="15.5" fill="#dceafe" stroke="#375c88" stroke-width="3" />
      <path
        d="M316 72V82L325 87"
        stroke="#26476c"
        stroke-width="2"
        stroke-linecap="round"
        fill="none"
      />
      <path d="M264 132L317 102 371 132Z" fill="#325780" />
      <path d="M274 134H362V176H274Z" fill="#e3e9e8" />
      <path
        d="M287 175V148M303 175V148M319 175V148M335 175V148M351 175V148"
        stroke="#375c88"
        stroke-linecap="round"
        stroke-width="10"
      />
      <path d="M251 176H381M237 182H395" stroke="#f7e5bf" stroke-width="5" />
      <g fill="#356e81" color="#284d63">
        <use href="#campus-pine" transform="translate(108 178) scale(1.45)" />
        <use href="#campus-pine" transform="translate(131 177) scale(1.02)" />
        <use href="#campus-pine" transform="translate(517 178) scale(1.72)" />
        <use href="#campus-pine" transform="translate(554 170) scale(1.4)" />
      </g>
      <path d="M0 218Q110 149 234 180T442 177Q544 145 650 154V230H0Z" fill="#528595" />
      <path d="M0 226Q155 174 259 192T463 189Q558 165 650 187V230H0Z" fill="#adcdef" />
      <path
        d="M143 207H273M326 205H427M227 217H357M435 215H462"
        stroke="#edf7ff"
        stroke-linecap="round"
        stroke-width="2"
      />
      <path d="M425 230Q503 192 578 185L650 180V230Z" fill="#234a68" />
      <g fill="#234a68" color="#234a68">
        <use href="#campus-pine" transform="translate(529 202) scale(1.4)" />
        <use href="#campus-pine" transform="translate(564 195) scale(2.3)" />
        <use href="#campus-pine" transform="translate(608 195) scale(3.1)" />
        <use href="#campus-pine" transform="translate(649 195) scale(2.7)" />
      </g>
    </svg>
  </header>
</template>

<style scoped>
.campus-masthead {
  position: relative;
  display: flex;
  align-items: center;
  overflow: hidden;
  background: linear-gradient(118deg, var(--surface) 24%, #dceaff);
  border: 1px solid var(--campus-border);
  box-shadow: var(--campus-shadow);
  border-radius: var(--campus-radius);
  min-height: 208px;
}
.intro {
  position: relative;
  z-index: 1;
  padding: 30px clamp(22px, 4.2vw, 50px);
}
h1 {
  font-size: clamp(30px, 3.3vw, 44px);
  font-weight: 760;
}
p {
  margin: 8px 0 20px;
  font-size: 15px;
}
.entry-links {
  display: flex;
  align-items: center;
  gap: 20px;
  font-size: 15px;
  font-weight: 560;
}
.entry-links a:first-child {
  background: #235cd7;
  color: white;
  padding: 9px 22px;
  border-radius: 24px;
}
.campus-scene {
  position: absolute;
  right: 0;
  bottom: 0;
  width: 62%;
  max-height: 100%;
  mask-image: linear-gradient(90deg, transparent, #000 25%);
}
.dark-mode .campus-masthead {
  background: linear-gradient(118deg, #20252d 24%, #2d4565);
}
.dark-mode .campus-scene {
  filter: brightness(0.76) saturate(0.8);
}
#campus-blog[data-cover='hidden'] .campus-scene {
  display: none;
}
#campus-blog[data-cover='hidden'] .campus-masthead {
  background: var(--campus-panel);
  min-height: 0;
}
@media (max-width: 820px) {
  .campus-scene {
    width: 58%;
  }
  p {
    max-width: 255px;
  }
}
@media (max-width: 600px) {
  .campus-masthead {
    flex-direction: column;
    align-items: stretch;
  }
  .campus-scene {
    position: relative;
    width: 100%;
    margin-top: -12px;
    mask-image: linear-gradient(90deg, transparent, #000 12%);
  }
  .intro {
    padding: 22px 20px 12px;
  }
  p {
    max-width: none;
    margin: 6px 0 14px;
    font-size: 14px;
  }
  .entry-links {
    font-size: 14px;
  }
}
</style>
