<template>
  <!-- Sem altura fixa: a logo era mais alta (h-20/h-24) que o h-20 do footer e
       estourava o container, o que no celular empurrava o texto para fora. -->
  <footer id="sobre" class="flex items-center justify-center px-4 py-4 sm:px-10 bg-white shadow text-slate-900">
    <div class="flex flex-col items-center gap-2 text-center sm:flex-row sm:gap-4">
      <img :src="logo" alt="Norte Data" class="h-14 w-auto sm:h-20" />
      <p class="text-sm text-slate-400">
        ©2026 Norte Data &mdash; Todos os direitos reservados.
      </p>
    </div>
  </footer>
</template>

<script setup>
import logo from '../../assets/logo/nortedata_logoenome-semfundo.png'

</script>