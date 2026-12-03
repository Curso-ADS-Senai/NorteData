<template>
  <div class="flex min-h-screen bg-gray-50">
    <Sidebar />

    <!-- A margem só existe de md para cima: no celular a sidebar é uma gaveta
         sobreposta e o conteúdo usa a largura inteira da tela. -->
    <div
      class="flex-1 min-w-0 transition-all duration-200"
      :class="ui.sidebarColapsada ? 'md:ml-20' : 'md:ml-64'"
    >
      <header
        class="flex items-center gap-3 sticky top-0 z-20 px-4 h-16 bg-white border-b border-gray-200 md:hidden"
      >
        <button
          type="button"
          @click="ui.alternarMenuMobile"
          aria-label="Abrir menu"
          class="flex items-center justify-center h-10 w-10 shrink-0 rounded text-slate-700 transition hover:bg-gray-100 cursor-pointer"
        >
          <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" class="h-6 w-6">
            <path stroke-linecap="round" stroke-linejoin="round" d="M4 7h16M4 12h16M4 17h16" />
          </svg>
        </button>

        <router-link to="/dashboard" class="flex items-center">
          <img :src="logo" alt="Norte Data" class="h-10 w-auto" />
        </router-link>
      </header>

      <main class="px-4 pt-6 pb-10 sm:px-6 lg:px-8 lg:pt-8">
        <slot />
      </main>
    </div>
  </div>
</template>

<script setup>
import Sidebar from './Sidebar.vue'
import logo from '../../assets/logo/nortedata_logoenome-semfundo.png'
import { useUiStore } from '../../stores/ui.js'

const ui = useUiStore()
</script>
