# Leitura integral da proposta técnica EVE

Fonte: supplied `Proposta tecnica EVE.pdf`, 24 páginas; texto extraído integralmente durante a auditoria (não publicado). Inspeção visual adicional das páginas 13, 19 e 20 confirmou a tabela de indicadores, os marcos e os 16 casos de teste. Data da leitura: 2026-12-07.

## Autoridade e limites

O PDF contém o pedido original de análise inicial, incluindo proibição de implementar, modificar arquivos, instalar dependências ou alterar infraestrutura (pp. 1, 21, 24). A instrução atual do usuário é seguir o MD, que autoriza produzir documentos de planejamento, um verificador Python e commit em branch base. Portanto, registrar a restrição histórica e não confundi-la com veto à documentação hoje solicitada. Nenhuma implementação funcional de produção foi solicitada nesta sessão.

O PDF não é um registro de implementação: suas cinco fases são uma proposta ajustável (pp. 18-20). Não afirmar que um requisito está entregue só por estar descrito nele. A afirmação de lançamento da SDE API em 19/11/2026 (p. 6) deve ser verificada em fonte oficial antes de virar fato técnico/decisão de integração. O presente levantamento extrai a proposta, não valida fórmulas ou contratos atuais.

## Objetivo e contexto

EVE Industrial Intelligence / Analisador de Produção e Lucratividade: apoiar fabricação e revenda de naves com custos reais, demanda, taxas, risco comercial e dados verificáveis; responder qual nave fabricar, em que quantidade, com quais materiais, investimento e perspectiva comercial (pp. 1, 23-24). Corporação inicialmente com dois fundadores de iguais responsabilidades e permissões; atividades de J-Space, mineração, logística, indústria e comércio (pp. 2, 17). Kisogo e Jita/The Forge são exemplos configuráveis, nunca constantes obrigatórias (p. 2).

## Catálogo de requisitos extraídos, com páginas

### Restrições de escopo e integração

1. Estender o projeto existente, preservando convenções e reutilizando integrações, cache, autenticação e armazenamento; evitar substituir stack/banco sem evidência técnica (pp. 2-3, 17-18, 21).
2. Registrar arquitetura real, módulos e arquivos que sustentam conclusões; comparar alternativas relevantes antes de cristalizar desenho (pp. 3, 22).
3. Configurar local industrial e local de venda; Kisogo/Jita não são valores fixos (p. 2).
4. Avaliar MVP em naves T1: fragatas, destroyers e industriais; cruzadores condicionais à viabilidade (p. 4).
5. Descobrir naves/blueprints por tipos, grupos e categorias oficiais; nenhuma lista manual permanente de nomes (p. 5).
6. Sigil, Kryos, Bestower, Tristan, Thrasher e Coercer são candidatos a teste, não recomendações permanentes (p. 5).
7. T2/T3/capitais/invenção/cadeias complexas ficam fora do MVP, mas desenho deve permitir evolução sem reestruturação total (pp. 5, 18, 21).
8. Não apresentar previsão como lucro garantido nem usar preço fixo como cotação atual (pp. 4, 13, 21).

### Fontes e catálogos

9. Validar contratos e disponibilidade dos endpoints na especificação oficial atual (pp. 5-6).
10. Ordens ESI: compra/venda, preço, volume, localização, profundidade e spread (p. 5).
11. Histórico ESI: volumes negociados, médias móveis, tendência, volatilidade e liquidez regional (pp. 5-6).
12. Preços ESI: distinguir average, adjusted e cotação executável; adjusted para cálculo industrial quando apropriado (p. 6).
13. Índices industriais ESI por sistema; investigar instalações quando necessárias (p. 6).
14. SDE oficial atual: tipos, blueprints, receita, quantidades, produto/run, tempo-base, grupos, categorias e atributos relevantes (pp. 6-7).
15. Versões/releases SDE identificáveis; rejeitar mistura de registros incompatíveis; investigar ETag, tabelas versionadas e atualização incremental (p. 7).
16. Fontes comunitárias apenas auxiliares de validação quando há fonte oficial; registrar origem/licença/limitações e evitar scraping desnecessário (p. 7).

### Motor industrial

17. Aplicar ME e bônus de instalação/rig aos materiais com arredondamento correto por job; job com 10 runs pode diferir de 10 jobs de 1 run (p. 8).
18. Quantificar materiais e custo por job e unidade, com cotação de aquisição ou valor econômico explícito (p. 8).
19. Identificar componentes intermediários e decidir justificadamente comprar no mercado ou fabricar recursivamente no MVP (p. 8).
20. Configurar tipo de blueprint, ME, TE, runs e produção por run (p. 8).
21. Custo de BPC quando aplicável; eventual amortização de BPO separada; não debitar BPO integral por unidade (p. 9).
22. Separar despesa operacional do lote e capital investido em BPO/estrutura/ferramentas (p. 9).
23. Validar fórmula industrial atual com EIV, System Cost Index, bônus, facility tax, SCC surcharge e demais encargos aplicáveis (p. 9).
24. Não aplicar SCI ao custo corrente dos materiais nem presumir que ME reduza EIV sem validação da fórmula (p. 9).
25. Parâmetros indisponíveis: configuráveis ou estimativas explicitamente identificadas, nunca valores inventados (p. 9).
26. Modo A: compra de insumos considerando preço, quantidade e disponibilidade (p. 10).
27. Modo B: custo de oportunidade dos recursos próprios pela receita de venda alternativa, nunca custo zero (pp. 9-10).
28. Separar lucro econômico, desembolso efetivo de ISK e capital imobilizado; comparar vender minerais vs fabricar (p. 10).
29. Avaliar logística de entrada/saída, frete e custos operacionais manuais; risco de transporte separado; não inventar frete (p. 10).
30. Calcular tempo com TE e parâmetros pertinentes, capital por lote, retorno por unidade/lote/período (pp. 4, 8, 15).
31. Responder fabricar vs comprar pronto e preço máximo aceitável dos materiais antes do prejuízo (p. 4).

### Mercado e demanda

32. Venda imediata: ordens de compra válidas para local/regras, volume disponível, consumo de múltiplas ordens, imposto e receita líquida (p. 11).
33. Não extrapolar melhor preço de pequena ordem para lote maior; explicitar preenchimento parcial (p. 11).
34. Ordem de venda: concorrentes relevantes, preços e quantidades, broker fee, sales tax, potencial custo de modificação, margem e risco de não vender no prazo (p. 11).
35. Separar venda imediata e venda por ordem; preço anunciado não é venda concluída (p. 11).
36. Liquidez: volume diário médio, médias 7/30 dias, dias negociados, volatilidade, spread, profundidade, estoque concorrente, lote/liquidez regional, tendência quando houver dados (p. 12).
37. Distinguir histórico regional, ordens presentes na estação e estimativa de absorção; nunca chamar volume regional de vendas em Jita (p. 12).
38. Não fornecer prazo de venda com falsa precisão; indicar proxy aproximado quando insuficiente (p. 12).

### Resultado, ranking e simulador

39. Indicadores: lucro unitário, margem líquida, ROI do lote, ISK/h fabricação, demanda, spread, concorrência, capital, transporte e confiabilidade (p. 13).
40. Ranking deve permitir priorizar margem, liquidez e baixo investimento, mantendo métricas econômicas explícitas (p. 13).
41. Score composto é opcional/a avaliar; se adotado, componentes explicáveis, pesos justificados/configuráveis e separados do lucro real (p. 13).
42. Não classificar prejuízo como excelente por volume alto; score positivo nunca é garantia (p. 13).
43. Avaliar indicador de qualidade/confiabilidade de dados (p. 13); avisos de frescor/incompletude são exigência independente (pp. 16-17).
44. Simulador de lote: materiais, capital, número de jobs, runs, custos, tempo, produção final, receita bruta, taxas, lucro, margem e breakeven (p. 15).
45. Cenários conservador/base/otimista são possibilidade a avaliar, com hipóteses transparentes e otimismo explicitamente hipotético (pp. 15-16).

### Interface

46. Integrar identidade/estrutura visual existente; avaliar seção específica conforme arquitetura (pp. 14-15).
47. Lista: nave, categoria, fábrica, mercado, preço de referência, materiais, indústria, total, lucro estimado, margem, volume, capital, classificação, timestamp (p. 14).
48. Detalhe: blueprint (ME/TE/runs/produto/tempo), materiais (quantidades/preços/custos), fabricação (local/taxas/bônus/tempo), mercado (ordens/histórico/concorrência), finanças (fabricação/venda imediata/ordem), cenários (pp. 14-15).
49. Filtros e parâmetros configuráveis, simulação de mudanças em quantidades/custos/eficiência/preços (pp. 15, 20).

### Qualidade, segurança e engenharia

50. Cache com validade por endpoint, ETag/condicionais, cabeçalhos ESI, 304, rate limits, paginação, retries limitados/backoff e falhas transitórias (p. 16).
51. Tratar indisponibilidade, incompletude e incompatibilidade SDE; não recalcular tudo por milhares de requisições individuais (p. 16).
52. Reutilizar cache de mercado entre telas; atualização incremental/em lotes, evitando repetir dados estáticos/históricos imutáveis (p. 16).
53. Todo resultado financeiro informa fonte/horário; dados antigos avisam, dados essenciais ausentes impedem lucro aparentemente preciso (pp. 16-17).
54. Respeitar gestão atual de acesso e igualdade dos dois fundadores (p. 17).
55. Preferir APIs públicas; não adicionar SSO privado sem necessidade; futuras integrações privadas documentam dados, scopes, autorização, proteção de tokens, permissões corporativas e isolamento entre usuários (p. 17).
56. Nunca expor segredos em código/log/resposta nem pedir credenciais para análise (p. 17).
57. Separar responsabilidades de coleta, normalização, indústria, inteligência de mercado, oportunidades e UI sem obrigar novos serviços/pastas/classes (pp. 17-18).
58. Compatibilidade, baixo acoplamento, manutenção, testabilidade e escala proporcional; evitar overengineering (p. 18).
59. Testes automatizados com dados de referência e comparação ao simulador do jogo; diferenças explicadas por premissas, nunca offsets arbitrários (pp. 20-21).

## Fases propostas pelo PDF (não status de entrega)

| Fase | Conteúdo | Dependência conceitual |
|---|---|---|
| 1 | Catálogo de naves/blueprints, fonte estática oficial, receitas, consistência | Base de todas as demais |
| 2 | Materiais, ME/TE, runs/arredondamento, SCI, taxas, custo total | 1 + preços e índices oficiais |
| 3 | Ordens, histórico, estratégias, liquidez/competição, cache | Infraestrutura existente + tipos de 1 |
| 4 | Margem, ROI, ISK/h, comparação, ranking, lotes | 2 e 3 |
| 5 | Oportunidades, detalhe, cenários, filtros | 4 |

A ordem 2/3 pode mudar pois custos dependem de preços; pode haver fases de integração/auditoria explícitas. Não tornar opcionais obrigatórios apenas porque estão perto de uma fase obrigatória.

## Dezesseis casos de aceitação explicitamente exigidos (p. 20)

1. ME 0 versus ME 10.
2. Uma unidade versus múltiplas runs.
3. Arredondamento de material por job.
4. Insumos comprados versus próprios.
5. SCI variável.
6. Facility tax variável.
7. Venda imediata versus ordem de venda.
8. Taxas comerciais variáveis por personagem/local.
9. Lote maior que profundidade das buy orders.
10. Nave com prejuízo.
11. Margem positiva e baixa liquidez.
12. Material sem cotação.
13. Histórico regional insuficiente.
14. ESI indisponível/falhando.
15. SDE incompatível/antigo.
16. Receita alterada após update oficial.

## Contradições/gaps a resolver na consolidação

- Proibição histórica de edição vs autorização atual do MD: documentar prevalência do pedido atual; produção permanece fora da tarefa.
- PDF pede T1 dirigido por dados; PR que usa fixture/receita manual não entrega catálogo oficial automaticamente.
- Fonte SDE nova é alegação a validar, não pressuposto. Esquema legado não pode ser assumido compatível.
- História regional versus cotação de estação é distinção central; não confundir filtros na UI com localização do histórico.
- Qualidade de dados é barreira de cálculo, não só um selo decorativo no ranking.
- Ranking simples obrigatório pode preceder score opcional; evitar inventar pesos ou termos de margem/ROI sem denominadores explícitos.
- Custo de oportunidade não equivale ao preço de compra dos minerais nem ao desembolso; devem ser três medidas separadas.
- BPO é capital reutilizável; BPC é despesa atribuível. Amortização BPO é opcional e separada.
- Jobs/runs/unidades devem ser entidades distintas, sobretudo produto por run > 1 e arredondamento por job.
- Atribuição regional de demanda não permite ETA preciso de venda nem transformar sell order em receita realizada.
- UI de cenários não obriga tríade conservador/base/otimista; essa tríade é avaliada como opcional no texto.
- Logística manual é estratégia aceita no MVP; risco separado, sem frete inventado.
- Invenção/T2/T3/capitais/SSO privado não são obrigatórios para declarar MVP completo.
- Breakeven, teto de custo dos insumos e fabricar vs comprar (p. 4) são fáceis de omitir se o plano seguir só os títulos das fases.
- Documentar licença/proveniência de fontes (p. 7), não apenas URL e timestamp.
- Critérios reais de conclusão requerem casos econômicos e comparação in-game; checker de IDs sozinho prova estrutura, não correção financeira.

## Questões de decisão previstas

Fronteira exata de classes T1; incluir cruzadores? Comprar componentes ou cálculo recursivo? Fonte SDE atual e release pinning? Fórmulas industriais oficiais e taxas variáveis? Políticas de frescor e missing data? Critérios de ranking; score opcional? Parâmetros logísticos manuais? Critério de validação in-game e tolerâncias? Essas perguntas não bloqueiam a documentação: registrar decisão proposta, inferida ou pendente, com dono e marco de resolução, sem inventar aprovação dos fundadores.
