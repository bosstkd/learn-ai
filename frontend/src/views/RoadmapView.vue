<template>
  <section>
    <h1>Your AI engineer roadmap</h1>
    <p data-test="welcome">Welcome, {{ session.user?.email }}! Your progress is now saved to your account.</p>
  </section>
</template>

<script setup>
import { session } from '../services/session'
</script>
