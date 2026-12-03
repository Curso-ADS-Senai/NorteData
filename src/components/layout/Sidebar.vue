<template>
  <!-- No celular a barra é uma gaveta sobreposta; este véu escurece o conteúdo e
       fecha o menu ao toque. A partir de md ele nunca aparece. -->
  <div
    v-if="ui.menuMobileAberto"
    @click="ui.fecharMenuMobile"
    class="fixed inset-0 z-30 bg-slate-900/60 md:hidden"
  />

  <aside
    class="flex flex-col shrink-0 fixed inset-y-0 left-0 z-40 h-screen w-64 bg-slate-900 text-white transition-all duration-200 md:translate-x-0"
    :class="[
      ui.menuMobileAberto ? 'translate-x-0' : '-translate-x-full',
      ui.sidebarColapsada ? 'md:w-20' : 'md:w-64',
    ]"
  >
    <div class="flex items-center justify-between bg-white">
      <router-link
        to="/dashboard"
        @click="ui.fecharMenuMobile"
        class="flex items-center justify-start px-6 py-6 transition-all duration-200"
        :class="ui.sidebarColapsada ? 'md:justify-center md:px-3' : ''"
      >
        <!-- shrink-0 evita que o flexbox comprima a largura da imagem (o que
             distorcia a logo); a altura muda por estado e a largura segue o
             aspect ratio natural do arquivo, sem esticar nem espremer.
             Na gaveta do celular vale sempre a logo completa: a versão só-ícone
             existe para a coluna estreita do desktop. -->
        <img
          :src="logoCompleto"
          alt="Norte Data"
          class="h-20 w-auto shrink-0 transition-all duration-200"
          :class="ui.sidebarColapsada ? 'md:hidden' : ''"
        />
        <img
          v-if="ui.sidebarColapsada"
          :src="logoIcone"
          alt="Norte Data"
          class="hidden h-8 w-auto shrink-0 md:block"
        />
      </router-link>

      <button
        type="button"
        @click="ui.fecharMenuMobile"
        aria-label="Fechar menu"
        class="flex items-center justify-center mr-4 h-10 w-10 shrink-0 rounded text-slate-500 transition hover:bg-gray-100 hover:text-slate-900 cursor-pointer md:hidden"
      >
        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" class="h-6 w-6">
          <path stroke-linecap="round" stroke-linejoin="round" d="M6 6l12 12M18 6L6 18" />
        </svg>
      </button>
    </div>

    <nav class="flex flex-col flex-1 gap-1 px-4 py-6 overflow-y-auto">
      <router-link
        v-for="item in itensVisiveis"
        :key="item.to"
        :to="item.to"
        :title="item.label"
        @click="ui.fecharMenuMobile"
        class="flex items-center gap-3 px-3 py-2 rounded text-sm font-medium text-slate-300 transition hover:bg-slate-800 hover:text-white"
        :class="ui.sidebarColapsada ? 'md:justify-center' : ''"
        active-class="bg-slate-800 text-white"
      >
        <img v-if="item.iconeSrc" :src="item.iconeSrc" :alt="item.label" class="h-5 w-5 shrink-0 object-contain" />
        <component v-else :is="item.icone" class="h-5 w-5 shrink-0" />
        <span :class="ui.sidebarColapsada ? 'md:hidden' : ''">{{ item.label }}</span>
      </router-link>
    </nav>

    <!-- Recolher/expandir só faz sentido na coluna fixa do desktop; na gaveta
         quem fecha é o X ou o véu. -->
    <button
      type="button"
      @click="ui.alternarSidebar"
      class="hidden items-center gap-3 px-4 py-3 border-t border-slate-800 text-sm font-medium text-slate-300 transition hover:bg-slate-800 hover:text-white cursor-pointer md:flex"
      :class="ui.sidebarColapsada ? 'md:justify-center' : ''"
    >
      <svg
        xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5"
        class="h-5 w-5 shrink-0 transition-transform"
        :class="ui.sidebarColapsada ? 'rotate-180' : ''"
      >
        <path stroke-linecap="round" stroke-linejoin="round" d="M11 19l-7-7 7-7M19 19l-7-7 7-7" />
      </svg>
      <span :class="ui.sidebarColapsada ? 'md:hidden' : ''">Recolher menu</span>
    </button>

    <router-link
      to="/perfil"
      title="Meu Perfil"
      @click="ui.fecharMenuMobile"
      class="flex items-center gap-3 px-4 py-4 border-t border-slate-800 text-sm font-medium text-slate-300 transition hover:bg-slate-800 hover:text-white"
      :class="ui.sidebarColapsada ? 'md:justify-center' : ''"
      active-class="bg-slate-800 text-white"
    >
      <span class="flex items-center justify-center h-8 w-8 shrink-0 rounded-full bg-slate-700 text-slate-300">
        <img :src="iconePerfil" alt="" class="h-5 w-5 object-contain" />
      </span>
      <span :class="ui.sidebarColapsada ? 'md:hidden' : ''">Meu Perfil</span>
    </router-link>

    <button
      type="button"
      @click="sair"
      title="Sair"
      class="flex items-center gap-3 px-4 py-4 border-t border-slate-800 text-sm font-medium text-slate-300 transition hover:bg-slate-800 hover:text-white cursor-pointer"
      :class="ui.sidebarColapsada ? 'md:justify-center' : ''"
    >
      <img :src="iconeLogout" alt="" class="h-5 w-5 shrink-0 object-contain" />
      <span :class="ui.sidebarColapsada ? 'md:hidden' : ''">Sair</span>
    </button>
  </aside>
</template>

<script setup>
import { h, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUiStore } from '../../stores/ui.js'
import { useAuthStore } from '../../stores/auth.js'
import logoCompleto from '../../assets/logo/nortedata_logoenome-semfundo.png'
import logoIcone from '../../assets/logo/nortedata_logosemfundo.png'
import iconeDashboard from '../../assets/logo/iconessidebar/iconedashboard.png'
import iconeCarteira from '../../assets/logo/iconessidebar/iconecarteira.png'
import iconeConsultoresImg from '../../assets/logo/iconessidebar/iconeconsultores.png'
import iconeUpload from '../../assets/logo/iconessidebar/iconeupload.png'
import iconeRelatorio from '../../assets/logo/iconessidebar/iconerelatorio.png'
import iconePerfil from '../../assets/logo/iconessidebar/iconeperfil.png'
import iconeLogout from '../../assets/logo/iconessidebar/iconelogout.png'

const ui = useUiStore()
const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

function sair() {
  ui.fecharMenuMobile()
  auth.logout()
  router.push('/login')
}

function icone(path) {
  return () =>
    h(
      'svg',
      { xmlns: 'http://www.w3.org/2000/svg', viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', 'stroke-width': 1.5 },
      [h('path', { 'stroke-linecap': 'round', 'stroke-linejoin': 'round', d: path })]
    )
}

// "Configurações" (/configuracoes) saiu daqui: era link para uma rota inexistente e
// virou a tela de Perfil, já linkada no rodapé da barra.
const itens = [
  { label: 'Painel Principal', to: '/dashboard', iconeSrc: iconeDashboard },
  { label: 'Evolução', to: '/evolucao', icone: icone('M3 17l6-6 4 4 7-7M16 8h5v5') },
  { label: 'Minha Carteira', to: '/relatorios', iconeSrc: iconeCarteira },
  { label: 'Importar Dados', to: '/upload', iconeSrc: iconeUpload },
  { label: 'Histórico de Uploads', to: '/historico-uploads', icone: icone('M12 8v4l3 3M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z') },
  { label: 'Relatório da Planilha', to: '/relatorio-validacao', iconeSrc: iconeRelatorio },
  { label: 'Consultores', to: '/consultores', iconeSrc: iconeConsultoresImg },
  { label: 'Usuários', to: '/usuarios', admin: true, icone: icone('M16 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0ZM4 21a6 6 0 0 1 12 0M20 8v4m-2-2h4') },
]

const itensVisiveis = computed(() =>
  itens.filter((item) => !item.admin || auth.usuario?.perfil === 'ADMIN')
)

// Rede de segurança: navegação por qualquer outro caminho (botão de uma tela,
// voltar do navegador) também fecha a gaveta.
watch(() => route.fullPath, ui.fecharMenuMobile)
</script>
