package dev.riftstrata.world.reshape;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;
import static dev.riftstrata.world.reshape.MineGradeLayout.*;
final class MineGradeAdmission {
 record Evaluation(AdaptiveStockSurfaceStructure.Plan plan,PoolElementStructurePiece source,MineModularLayout layout){
  static Evaluation rejected(AdaptiveStockSurfaceStructure.Plan p){return new Evaluation(p,null,null);}
 }
 interface Leaf { Evaluation evaluate(MineGradeLayout layout,MineGradeAdmission gate); }
 private final Structure.GenerationContext context;private final MineDryTerrainMemo terrain;private final Leaf leaf;
 private MineGradeCavity.Work work;private final ContinuationBudget canonical=new ContinuationBudget();
 private final long[] rows=new long[2],supports=new long[2],stockVisits=new long[2],stockCaptures=new long[2];
 // Separate old one-shot structural/geometry allowances, cumulative across
 // every leaf of each legitimate phase. No terrain permission is added.
 static final long MAX_AUTHORED=33L*180972,MAX_STRUCT_INITIAL=127542,MAX_STRUCT_TRANSFER=117686;
 static final long TYPED=32768,ROUTE=42462,PARTS=25,SHAFT=2L*7*28*7,COLLARS=168;
 // Logical role lookup unit: a source column (<=384 rows) or immutable
 // route tile membership (<=ROUTE rows); actual authored loops paid separately.
 static final long LAYOUT_ROLE=2*TYPED+PARTS+10+11L*193+4*SHAFT+264;
 static final long ROLE_BASE=2*(2*ROUTE+PARTS)+2*ROUTE+2*(2*136+264+324)+46*SHAFT+ROUTE+TYPED+4*11+8*SHAFT+8*COLLARS;
 static final long MAX_ROLE_INITIAL=ROLE_BASE+LAYOUT_ROLE+4*2*136+128L*16*(15*PARTS+10)+1000000+2*128L*(1+16);
 static final long MAX_ROLE_TRANSFER=ROLE_BASE+2*128L*(15*PARTS+10+384+1);
 static final long MAX_RELATION=2L*272*272*(4096+(96+16)*512);
 private final long[] authored=new long[2],structural=new long[2],roles=new long[2],relations=new long[2];
 private record HeightKey(int x,int z,Heightmap.Types type){}
 private final Map<HeightKey,Integer> heights=new HashMap<>();private final Map<Long,NoiseColumn> endpointColumns=new HashMap<>();private int heightAttempts,columnAttempts;
 private record RootKey(BlockPos origin,Rotation turn,int arm,int port){}
 private record ShaftKey(BlockPos origin,Rotation global,Group group,int height,boolean east,Point delta,Rotation turn){}
 private enum RootResult{CLEAR,REJECT,WET_AIR}
 private final Map<RootKey,RootResult> rootMemo=new HashMap<>();private final Map<ShaftKey,Boolean> shaftMemo=new HashMap<>();private final Map<Integer,List<BlockPos>> rootRoles=new HashMap<>();
 private static final Comparator<BlockPos> ORDER=Comparator.<BlockPos>comparingInt(BlockPos::getX).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ);
 private MineGradeLayout acceptedLayout;private Evaluation accepted;private boolean consumed,transferAllowed;
 private final Map<NativeStructureProtection.Survey.EvidenceKey,NativeStructureProtection.Survey.StockAuthority> stock;
 private final Map<NativeStructureProtection.Survey.EvidenceKey,NativeStructureProtection.Survey.DirectedAuthority> higher=new HashMap<>();
 private int higherCount,higherBoxes;
 int higherCount(){return higherCount;}
 NativeStructureProtection.Verdict observeStock(NativeStructureProtection.Survey.EvidenceKey key,NativeStructureProtection.Survey.StockAuthority authority){
  work().op();var verdict=authority.equals(stock.get(key))?NativeStructureProtection.Verdict.CLEAR:NativeStructureProtection.Verdict.UNKNOWN;return verdict;
 }
 boolean stockStable(Map<NativeStructureProtection.Survey.EvidenceKey,NativeStructureProtection.Survey.StockAuthority> now,BoundingBox envelope){
  for(var e:now.entrySet()){work().op();var expected=stock.get(e.getKey());if(expected!=null?!expected.equals(e.getValue()):e.getValue().verdict()!=NativeStructureProtection.Verdict.CLEAR||e.getValue().relocatedOcean()||e.getValue().extensions().isEmpty()||e.getValue().relevant(envelope)){return false;}}return true;
 }
 NativeStructureProtection.Verdict observeHigher(NativeStructureProtection.Survey.EvidenceKey key,NativeStructureProtection.Survey.DirectedAuthority authority){
  work().op();if(!authority.knownProvider()||authority.verdict()==NativeStructureProtection.Verdict.UNKNOWN||authority.memberOrder().isEmpty()||authority.memberOrder().stream().anyMatch(x->x.startsWith("|"))||authority.reversePresent()!=!authority.logical().isEmpty()){return NativeStructureProtection.Verdict.UNKNOWN;}
  var expected=higher.get(key);if(expected!=null){
   // Opaque reverse protection cannot be proved identical across an actual
   // directed LRU re-resolution. Identical absent evidence has no reverse authority.
   var verdict=expected.equals(authority)||expected.sameAbsent(authority)?NativeStructureProtection.Verdict.CLEAR:NativeStructureProtection.Verdict.UNKNOWN;return verdict;
  }
  if(higher.size()>=MAX_STOCK||higherBoxes+authority.logical().size()>MAX_STOCK){throw new MineGradeCavity.Limit();}
  for(var box:authority.logical())work().op();higher.put(key,authority);higherBoxes+=authority.logical().size();if(!authority.logical().isEmpty())higherCount++;return NativeStructureProtection.Verdict.CLEAR;
 }
 MineGradeAdmission(Structure.GenerationContext c,MineDryTerrainMemo t,Leaf l,Map<NativeStructureProtection.Survey.EvidenceKey,NativeStructureProtection.Survey.StockAuthority> frozenStock){context=Objects.requireNonNull(c);terrain=Objects.requireNonNull(t);leaf=Objects.requireNonNull(l);stock=Map.copyOf(frozenStock);if(!terrain.matches(c)||stock.isEmpty()||stock.size()>256)throw new MineGradeCavity.Limit();}
 void bind(MineGradeCavity.Work w){if(work!=null){throw new MineGradeCavity.Limit();}work=Objects.requireNonNull(w);}
 MineGradeCavity.Work work(){return Objects.requireNonNull(work);} ContinuationBudget canonical(){return canonical;}
 private static int phase(boolean t){return t?1:0;}
 private void ledger(long[] ledger,boolean t,long n,long cap,String metric){checkPhase(t);int i=phase(t);if(n<0||n>cap-ledger[i]){throw new MineGradeCavity.Limit();}ledger[i]+=n;}
 void authored(boolean t,long n){ledger(authored,t,n,MAX_AUTHORED,"authored");}
 void structural(boolean t,long n){ledger(structural,t,n,t?MAX_STRUCT_TRANSFER:MAX_STRUCT_INITIAL,"structural");}
 void role(boolean t,long n){ledger(roles,t,n,t?MAX_ROLE_TRANSFER:MAX_ROLE_INITIAL,"role");}
 void relation(boolean t,long n){ledger(relations,t,n,MAX_RELATION,"relation");}
 void row(boolean t){if(++rows[phase(t)]>250000){throw new MineGradeCavity.Limit();}}
 void support(boolean t){if(++supports[phase(t)]>1000000){throw new MineGradeCavity.Limit();}}
 void stockVisit(boolean t){if(++stockVisits[phase(t)]>1000000){throw new MineGradeCavity.Limit();}}
 void stockCapture(boolean t){if(++stockCaptures[phase(t)]>100000){throw new MineGradeCavity.Limit();}}
 void transferPhase(){if(transferAllowed){throw new MineGradeCavity.Limit();}transferAllowed=true;}
 void checkPhase(boolean t){if(t!=transferAllowed){throw new MineGradeCavity.Limit();}}
 NoiseColumn column(int x,int z){return terrain.column(x,z);}
 int height(int x,int z,Heightmap.Types type){work().op();var k=new HeightKey(x,z,type);var hit=heights.get(k);if(hit!=null)return hit;if(heightAttempts>=6){throw new MineGradeCavity.Limit();}heightAttempts++;int v=context.chunkGenerator().getBaseHeight(x,z,type,context.heightAccessor(),context.randomState());heights.put(k,v);return v;}
 NoiseColumn endpointColumn(int x,int z){work().op();long k=ChunkPos.asLong(x,z);var hit=endpointColumns.get(k);if(hit!=null)return hit;if(columnAttempts>=8){throw new MineGradeCavity.Limit();}columnAttempts++;var v=column(x,z);endpointColumns.put(k,v);return v;}
 private BlockPos world(BlockPos p,BlockPos origin,Rotation turn){return origin.offset(StructureTemplate.transform(p,Mirror.NONE,turn,BlockPos.ZERO));}
 private boolean bounds(BlockPos p,BlockPos world,Box legal){return legal.contains(new Point(p.getX(),p.getY(),p.getZ()))&&world.getY()>=context.heightAccessor().getMinBuildHeight()+1&&world.getY()<=context.heightAccessor().getMaxBuildHeight()-2;}
 private record ActualRow(BlockState state,CompoundTag tag){boolean tagged(){return tag!=null;}}
 private record TemplateProof(StructureTemplate template,boolean verified){}
 private final Map<String,TemplateProof> templateProofs=new HashMap<>();
 private final Map<String,List<BlockPos>> rootShellBoundaries=new HashMap<>();
 private record TemplateRows(Map<BlockPos,ActualRow> rows,ListTag entities){}
 private static TemplateRows rows(StructureTemplate template,Vec3i size,java.util.function.LongConsumer charge){
  if(!template.getSize().equals(size))return null;long volume=(long)size.getX()*size.getY()*size.getZ();charge.accept(volume);var n=template.save(new CompoundTag());
  if(n.contains("palettes")||!n.contains("palette",Tag.TAG_LIST)||!n.contains("blocks",Tag.TAG_LIST)||!n.contains("entities",Tag.TAG_LIST))return null;
  if(!(n.get("palette")instanceof ListTag palette)||!(n.get("blocks")instanceof ListTag blocks)||!(n.get("entities")instanceof ListTag entities)||palette.getElementType()!=Tag.TAG_COMPOUND||blocks.getElementType()!=Tag.TAG_COMPOUND||!entities.isEmpty()&&entities.getElementType()!=Tag.TAG_COMPOUND)return null;
  if(palette.isEmpty()||palette.size()>volume||blocks.size()>volume||entities.size()>1+MineNetworkWing.residentCount())return null;
  var states=new ArrayList<BlockState>();charge.accept(palette.size());for(var raw:palette){var state=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),(CompoundTag)raw);if(!NbtUtils.writeBlockState(state).equals(raw))return null;states.add(state);}
  var out=new HashMap<BlockPos,ActualRow>();charge.accept(blocks.size());for(var raw:blocks){var row=(CompoundTag)raw;var q=row.getList("pos",Tag.TAG_INT);int i=row.getInt("state");if(q.size()!=3||!row.contains("state",Tag.TAG_INT)||i<0||i>=states.size())return null;var p=new BlockPos(q.getInt(0),q.getInt(1),q.getInt(2));if(p.getX()<0||p.getX()>=size.getX()||p.getY()<0||p.getY()>=size.getY()||p.getZ()<0||p.getZ()>=size.getZ()||row.contains("nbt")&&!row.contains("nbt",Tag.TAG_COMPOUND)||out.putIfAbsent(p,new ActualRow(states.get(i),row.contains("nbt")?row.getCompound("nbt").copy():null))!=null)return null;}
  return new TemplateRows(Map.copyOf(out),entities.copy());
 }
 private boolean templateProof(String asset,java.util.function.Predicate<StructureTemplate> verify){
  work().op();var actual=context.structureTemplateManager().get(new ResourceLocation(asset)).orElse(null);var before=templateProofs.get(asset);
  if(before!=null){if(before.template()!=actual){throw new MineGradeCavity.Limit();}boolean cachedVerified=before.verified();return cachedVerified;}
  if(templateProofs.size()>=8){throw new MineGradeCavity.Limit();}
  boolean ok=actual!=null&&verify.test(actual);templateProofs.put(asset,new TemplateProof(actual,ok));return ok;
 }
 private void checkTemplateIdentities(){for(var e:templateProofs.entrySet()){work().op();if(context.structureTemplateManager().get(new ResourceLocation(e.getKey())).orElse(null)!=e.getValue().template()){throw new MineGradeCavity.Limit();}}}
 // Exact previously completed native root negative, only an offer-order
 // hint. Same solver/origin/rotation/arm/port and current manager identity.
 // No new terrain query, no original per-choice counter/marker pollution.
 boolean priorityRootNegative(int arm,BlockPos origin,Rotation turn,int port){
  work().op();var evidence=rootMemo.get(new RootKey(origin.immutable(),turn,arm,port));if(evidence==null||evidence==RootResult.CLEAR)return false;
  var asset=MineGradeLayout.upperRootAsset(arm,port);var before=templateProofs.get(asset);
  if(before==null||!before.verified())return false;
  work().op();if(context.structureTemplateManager().get(new ResourceLocation(asset)).orElse(null)!=before.template()){
   throw new MineGradeCavity.Limit();}
  if(MineGradeLayout.splitRootPort(port)){var rear=templateProofs.get(MineGradeLayout.upperReturnAsset(arm));work().op();if(rear==null||!rear.verified()||context.structureTemplateManager().get(new ResourceLocation(MineGradeLayout.upperReturnAsset(arm))).orElse(null)!=rear.template())throw new MineGradeCavity.Limit();}
  if(MineGradeLayout.footingPort(port)){var name=MineGradeLayout.footingAsset(port);var footing=templateProofs.get(name);work().op();if(footing==null||!footing.verified()||context.structureTemplateManager().get(new ResourceLocation(name)).orElse(null)!=footing.template())throw new MineGradeCavity.Limit();}
  return true;
 }
 boolean priorityWetRootNegative(int arm,BlockPos origin,Rotation turn,int port){
  work().op();return rootMemo.get(new RootKey(origin.immutable(),turn,arm,port))==RootResult.WET_AIR&&priorityRootNegative(arm,origin,turn,port);
 }
 private static boolean oldMandatoryAir(int port,BlockPos p){
  int h=MineGradeLayout.upperFloor(port);return MineGradeLayout.raisedUpperRole(port,p)==3||p.getX()>=2&&p.getX()<=4&&p.getY()>=h&&p.getY()<=h+2&&p.getZ()>=20&&p.getZ()<=22;
 }
 /** Port26 source authority: two dense native templates, fixed canonical
  * normalization, exact original loot/resident identity. No synthetic rows. */
 static java.util.function.Function<BlockPos,BlockState> splitRootRows(int arm,StructureTemplate front,StructureTemplate rear,java.util.function.LongConsumer charge){
  if(arm<0||arm>1||front==null||rear==null||front==rear)return null;
  var f=rows(front,new Vec3i(10,11,15),charge);var r=rows(rear,new Vec3i(9,11,8),charge);
  if(f==null||r==null||f.rows().size()!=1650||r.rows().size()!=792||r.entities().size()!=0||f.entities().size()!=(arm==0?1:0))return null;
  var merged=new HashMap<BlockPos,ActualRow>();
  for(var e:f.rows().entrySet()){charge.accept(1);if(merged.putIfAbsent(e.getKey(),e.getValue())!=null)return null;}
  for(var e:r.rows().entrySet()){charge.accept(1);if(merged.putIfAbsent(e.getKey().offset(1,0,15),e.getValue())!=null)return null;}
  if(merged.size()!=2442)return null;
  for(var e:merged.entrySet()){charge.accept(1);var row=e.getValue();
   if(row.state().is(Blocks.STRUCTURE_VOID)||row.state().is(Blocks.STRUCTURE_BLOCK)||row.state().is(Blocks.JIGSAW))return null;
   if(row.tagged()!=e.getKey().equals(new BlockPos(3,1,17))||row.state().hasBlockEntity()!=row.tagged()||!row.state().getFluidState().isEmpty())return null;
   if(e.getKey().getX()==1&&e.getKey().getZ()>=15&&!row.state().isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,e.getKey()))return null;
   if(row.tagged()&&(!row.state().equals(Blocks.BARREL.defaultBlockState().setValue(net.minecraft.world.level.block.BarrelBlock.FACING,net.minecraft.core.Direction.UP).setValue(net.minecraft.world.level.block.BarrelBlock.OPEN,false))||!row.tag().getAllKeys().equals(Set.of("id","LootTable"))||!row.tag().getString("id").equals("minecraft:barrel")||!row.tag().getString("LootTable").equals("riftstrata:chests/wilderness/mine")))return null;
  }
  if(arm==0){var e=f.entities().getCompound(0);var q=e.getList("blockPos",Tag.TAG_INT);var pos=e.getList("pos",Tag.TAG_DOUBLE);var tag=e.getCompound("nbt");
   if(q.size()!=3||q.getInt(0)!=7||q.getInt(1)!=1||q.getInt(2)!=9||pos.size()!=3||pos.getDouble(0)!=7.5||pos.getDouble(1)!=1||pos.getDouble(2)!=9.5||!tag.getAllKeys().equals(Set.of("id","PersistenceRequired"))||!tag.getString("id").equals("riftstrata:silent_miner")||!tag.contains("PersistenceRequired",Tag.TAG_BYTE)||tag.getByte("PersistenceRequired")!=1)return null;
  }
  return p->{var row=merged.get(p);return row==null||row.tagged()?null:row.state();};
 }
 /** A native column candidate only. Final foreign/stock/route protection is
  * still checked by the existing Solver and prospective/transfer leaf.
  * The selected depth counts the wet original anchor and negative wet rows;
  * its bottom template block is the first dry bearing, and the next block
  * below remains an independent read-only bearing witness. */
 private record RaftAuthority(int arm,BlockPos origin,Rotation turn,Box legal,MineRaftPlan plan){}
 private RaftAuthority selectedRaft;
 MineRaftPlan raft(){return selectedRaft==null?null:selectedRaft.plan();}
 int selectHighFooting(int arm,BlockPos origin,Rotation turn,Box legal){
  checkPhase(false);selectedRaft=null;
  var selected=highFootingChoice(arm,origin,turn,legal);
  if(selected.plan()!=null)selectedRaft=new RaftAuthority(arm,origin.immutable(),turn,legal,selected.plan());
  return selected.port();
 }
 private record HighFootingChoice(int port,MineRaftPlan plan){}
 private static HighFootingChoice originalHigh(){return new HighFootingChoice(26,null);}
 /** Exactly the existing anchor observations. A second source-water anchor
  * can request only the shared bounded multi-column proof, without moving
  * the root, reserving a further representative or increasing a cap. */
 private HighFootingChoice highFootingChoice(int arm,BlockPos origin,Rotation turn,Box legal){
  if(arm<0||arm>1)throw new MineGradeCavity.Limit();
  var anchorStates=new HashMap<BlockPos,BlockState>();var anchorColumns=new HashMap<BlockPos,NoiseColumn>();
  BlockPos selected=null;NoiseColumn selectedColumn=null;int wet=0;
  for(var p:MineRaisedClosure.roster(26)){
   work().op();if(!MineRaisedClosure.isAnchor(26,p))continue;
   var q=world(p,origin,turn);if(!bounds(p,q,legal))return originalHigh();
   row(false);support(false);var col=column(q.getX(),q.getZ());var state=col.getBlock(q.getY());
   if(state==null)return originalHigh();
   if(anchorStates.putIfAbsent(p.immutable(),state)!=null)throw new MineGradeCavity.Limit();
   anchorColumns.put(p.immutable(),col);
   if(state.getFluidState().isEmpty())continue;
   if(!MineFooting.sourceWater(state))return originalHigh();
   wet++;if(wet==1){selected=p.immutable();selectedColumn=col;}
  }
  if(wet==0)return originalHigh();
  if(wet==1){
   if(!MineRaisedClosure.supportState(26,selected,Blocks.DEEPSLATE_BRICKS.defaultBlockState()))return originalHigh();
   var anchorWorld=world(selected,origin,turn);var tile=new ChunkPos(anchorWorld);
   for(int depth=1;depth<=7;depth++){
    work().op();var p=selected.below(depth);var q=world(p,origin,turn);
    if(!bounds(p,q,legal)||!tile.equals(new ChunkPos(q)))return originalHigh();
    row(false);support(false);var state=selectedColumn.getBlock(q.getY());
    if(state==null)return originalHigh();
    if(MineFooting.sourceWater(state))continue;
    if(!nativeFootingBearing(state,q,true))return originalHigh();
    var below=p.below();var bearing=world(below,origin,turn);
    work().op();if(!bounds(below,bearing,legal)||!tile.equals(new ChunkPos(bearing)))return originalHigh();
    row(false);support(false);var bed=selectedColumn.getBlock(bearing.getY());
    if(!nativeFootingBearing(bed,bearing,false))return originalHigh();
    return new HighFootingChoice(MineGradeLayout.makeFootingPort(selected,depth),null);
   }
   return originalHigh();
  }
  var anchors=MineRaftPlan.anchors();if(anchors.size()!=28||anchorStates.size()!=28)throw new MineGradeCavity.Limit();
  var cols=new ArrayList<List<BlockState>>();var worldAnchors=new ArrayList<BlockPos>();
  for(var local:anchors){
   work().op();var level=anchorStates.get(local);var column=anchorColumns.get(local);if(level==null||column==null)throw new MineGradeCavity.Limit();
   var at=world(local,origin,turn);worldAnchors.add(at.immutable());
   var states=new ArrayList<BlockState>();states.add(level);
   if(!level.getFluidState().isEmpty()){
    var tile=new ChunkPos(at);boolean complete=false;
    for(int depth=1;depth<=7;depth++){
     work().op();var p=local.below(depth);var q=world(p,origin,turn);
     if(!bounds(p,q,legal)||!tile.equals(new ChunkPos(q)))return originalHigh();
     row(false);support(false);var state=column.getBlock(q.getY());if(state==null)return originalHigh();states.add(state);
     if(MineFooting.sourceWater(state))continue;
     // The first natural dry contact and its lower witness are read-only.
     // The shared rule distinguishes a stable column from the single
     // laterally supported void case and accepts no unknown material.
     if(!MineFooting.nativeBearing(state,q))return originalHigh();
     var below=p.below();var bearing=world(below,origin,turn);
     work().op();if(!bounds(below,bearing,legal)||!tile.equals(new ChunkPos(bearing)))return originalHigh();
     row(false);support(false);var bed=column.getBlock(bearing.getY());if(bed==null)return originalHigh();states.add(bed);complete=true;break;
    }
    if(!complete)return originalHigh();
   }
   cols.add(List.copyOf(states));
  }
  // Existing operation ledger also pays a conservative upper bound for
  // shared rule work: five roster passes for correspondence, one inspect
  // and one decode, up to four neighbour index scans, two bearing checks
  // per anchor; each row can be visited twice (null check and water prefix).
  for(int i=MineRaftPlan.inspectionUnits(cols);i>0;i--)work().op();
  var plan=MineRaftPlan.inspect(List.copyOf(cols),List.copyOf(worldAnchors));
  return plan.isPresent()?new HighFootingChoice(MineRaftPlan.PORT,plan.get()):originalHigh();
 }
 private int nativeFootingPort(int arm,BlockPos origin,Rotation turn,Box legal){
  if(arm<0||arm>1)throw new MineGradeCavity.Limit();
  BlockPos selected=null;NoiseColumn selectedColumn=null;
  // The actual legacy roster is canonical and independent of world seed.
  for(var p:MineRaisedClosure.roster(26)){
   work().op();if(!MineRaisedClosure.isAnchor(26,p))continue;
   var q=world(p,origin,turn);if(!bounds(p,q,legal))return 26;
   row(false);support(false);var col=column(q.getX(),q.getZ());var nativeState=col.getBlock(q.getY());
   if(nativeState==null)return 26;
   // Preserve every ordinary original dry anchor. Only the exact single
   // authored full-brick wet anchor may opt into the new v5 footprint.
   if(nativeState.getFluidState().isEmpty())continue;
   if(selected!=null||!MineRaisedClosure.supportState(26,p,Blocks.DEEPSLATE_BRICKS.defaultBlockState())||!MineFooting.sourceWater(nativeState))return 26;
   selected=p.immutable();selectedColumn=col;
  }
  if(selected==null)return 26;
  var anchorWorld=world(selected,origin,turn);var tile=new ChunkPos(anchorWorld);
  for(int depth=1;depth<=7;depth++){
   work().op();var p=selected.below(depth);var q=world(p,origin,turn);
   if(!bounds(p,q,legal)||!tile.equals(new ChunkPos(q)))return 26;
   row(false);support(false);var state=selectedColumn.getBlock(q.getY());
   if(state==null)return 26;
   if(MineFooting.sourceWater(state))continue;
   if(!nativeFootingBearing(state,q,true))return 26;
   // This natural block is the dry authored contact (must be safe to
   // replace in the existing writer), not permission to consume -d-1.
   var below=p.below();var bearing=world(below,origin,turn);
   work().op();if(!bounds(below,bearing,legal)||!tile.equals(new ChunkPos(bearing)))return 26;
   row(false);support(false);var bed=selectedColumn.getBlock(bearing.getY());
   if(!nativeFootingBearing(bed,bearing,false))return 26;
   return MineGradeLayout.makeFootingPort(selected,depth);
  }
  return 26; // no finite supported column proved
 }
 private static boolean nativeFootingBearing(BlockState state,BlockPos at,boolean writable){
  // Shared exact modular native bearing classifier; a bedrock read-only
  // contact can carry load, but cannot become a new writable foot.
  return MineFooting.nativeBearing(state,at)&&(!writable||!state.is(Blocks.BEDROCK));
 }
 private boolean footingTemplate(int port){
  int depth=MineGradeLayout.footingDepth(port);var asset=MineGradeLayout.footingAsset(port);
  return templateProof(asset,t->{
   var actual=rows(t,new Vec3i(1,depth,1),n->authored(false,n));
   if(actual==null||actual.rows().size()!=depth||!actual.entities().isEmpty())return false;
   for(int y=0;y<depth;y++){authored(false,1);var r=actual.rows().get(new BlockPos(0,y,0));
    if(r==null||r.tagged()||!r.state().equals(Blocks.DEEPSLATE_BRICKS.defaultBlockState()))return false;
   }
   return true;
  });
 }
 boolean rootRoleGate(int arm,BlockPos origin,Rotation turn,Box legal,int port){
  if(port==0){return true;}
  var asset=MineGradeLayout.upperRootAsset(arm,port);
  if(MineGradeLayout.splitRootPort(port)){
   var rearAsset=MineGradeLayout.upperReturnAsset(arm);
   work().op();var front=context.structureTemplateManager().get(new ResourceLocation(asset)).orElse(null);
   work().op();var rear=context.structureTemplateManager().get(new ResourceLocation(rearAsset)).orElse(null);
   var first=templateProofs.get(asset);var second=templateProofs.get(rearAsset);
   if(first!=null||second!=null){
    if(first==null||second==null||first.template()!=front||second.template()!=rear||!first.verified()||!second.verified())throw new MineGradeCavity.Limit();
   }else{
    // The original cap is on actual source identities, including both split templates.
    if(templateProofs.size()>6||front==null||rear==null||front==rear)throw new MineGradeCavity.Limit();
    var merged=splitRootRows(arm,front,rear,n->authored(false,n));
    if(merged==null)throw new MineGradeCavity.Limit();
    var boundary=MineRaisedClosure.boundary(26,merged,n->role(false,n));
    if(boundary.isEmpty())throw new MineGradeCavity.Limit();
    work().op();if(context.structureTemplateManager().get(new ResourceLocation(asset)).orElse(null)!=front)throw new MineGradeCavity.Limit();
    work().op();if(context.structureTemplateManager().get(new ResourceLocation(rearAsset)).orElse(null)!=rear)throw new MineGradeCavity.Limit();
    templateProofs.put(asset,new TemplateProof(front,true));templateProofs.put(rearAsset,new TemplateProof(rear,true));rootShellBoundaries.put(asset,boundary.get());
   }
  }else if(!templateProof(asset,t->{var rows=rows(t,new Vec3i(10,11,23),n->authored(false,n));if(rows==null||rows.rows().size()!=2530||rows.entities().size()!=(arm==0?1:0))return false;
   authored(false,rows.rows().size());for(var e:rows.rows().entrySet()){var r=e.getValue();if(r.state().is(Blocks.STRUCTURE_VOID)||r.state().is(Blocks.STRUCTURE_BLOCK)||r.state().is(Blocks.JIGSAW))return false;if(r.tagged()!=e.getKey().equals(new BlockPos(3,1,17)))return false;if(r.tagged()&&(!r.state().is(Blocks.BARREL)||!r.tag().getAllKeys().equals(Set.of("id","LootTable"))||!r.tag().getString("id").equals("minecraft:barrel")||!r.tag().getString("LootTable").equals("riftstrata:chests/wilderness/mine")))return false;}
   if(arm==0){var e=rows.entities().getCompound(0);var q=e.getList("blockPos",Tag.TAG_INT);var pos=e.getList("pos",Tag.TAG_DOUBLE);var tag=e.getCompound("nbt");if(q.size()!=3||q.getInt(0)!=7||q.getInt(1)!=1||q.getInt(2)!=9||pos.size()!=3||pos.getDouble(0)!=7.5||pos.getDouble(1)!=1||pos.getDouble(2)!=9.5||!tag.getAllKeys().equals(Set.of("id","PersistenceRequired"))||!tag.getString("id").equals("riftstrata:silent_miner")||!tag.contains("PersistenceRequired",Tag.TAG_BYTE)||tag.getByte("PersistenceRequired")!=1)return false;}
   java.util.function.Function<BlockPos,BlockState> src=p->{var r=rows.rows().get(p);return r==null||r.tagged()?null:r.state();};if(!AdaptiveSurfacePiece.upperApertureRows(port,src,n->role(false,n)))return false;var boundary=MineRaisedClosure.boundary(port,src,n->role(false,n));if(boundary.isEmpty())return false;rootShellBoundaries.put(asset,boundary.get());return true;})){if(MineGradeLayout.highPorchPort(port))throw new MineGradeCavity.Limit();return true;}
  String boundaryKey=asset;
  if(MineGradeLayout.footingPort(port)){
   if(!footingTemplate(port))throw new MineGradeCavity.Limit();
   // Independent exact proof of the combined authored roles. These
   // identities were checked above; the new column has only verified,
   // untagged, identical full-brick rows. No inferred terrain or source row.
   boundaryKey=asset+"#"+port;
   if(!rootShellBoundaries.containsKey(boundaryKey)){
    var front=templateProofs.get(asset);var rear=templateProofs.get(MineGradeLayout.upperReturnAsset(arm));
    if(front==null||rear==null||!front.verified()||!rear.verified())throw new MineGradeCavity.Limit();
    var original=splitRootRows(arm,front.template(),rear.template(),n->authored(false,n));
    if(original==null)throw new MineGradeCavity.Limit();
    var anchor=MineGradeLayout.footingAnchor(port);int depth=MineGradeLayout.footingDepth(port);
    java.util.function.Function<BlockPos,BlockState> exactSource=p->p.getY()<0&&p.getY()>=-depth&&p.getX()==anchor.getX()&&p.getZ()==anchor.getZ()?Blocks.DEEPSLATE_BRICKS.defaultBlockState():original.apply(p);
    var actualBoundary=MineRaisedClosure.boundary(port,exactSource,n->role(false,n));
    if(actualBoundary.isEmpty()||!actualBoundary.get().equals(rootShellBoundaries.get(asset)))throw new MineGradeCavity.Limit();
    rootShellBoundaries.put(boundaryKey,actualBoundary.get());
   }
  }
  MineRaftPlan raft=null;java.util.function.Function<BlockPos,BlockState> raftSource=null;
  if(port==MineRaftPlan.PORT){
   work().op();var selected=selectedRaft;
   if(selected==null||selected.arm()!=arm||!selected.origin().equals(origin)||selected.turn()!=turn||!selected.legal().equals(legal))return false;
   var now=highFootingChoice(arm,origin,turn,legal);
   if(now.port()!=port||now.plan()==null||!Arrays.equals(selected.plan().depths(),now.plan().depths()))return false;
   raft=selected.plan(); // Never replace the instance held by the high-root solver.
   var front=templateProofs.get(asset);var rear=templateProofs.get(MineGradeLayout.upperReturnAsset(arm));
   if(front==null||rear==null||!front.verified()||!rear.verified())throw new MineGradeCavity.Limit();
   raftSource=splitRootRows(arm,front.template(),rear.template(),n->authored(false,n));
   if(raftSource==null)throw new MineGradeCavity.Limit();
   for(var p:MineRaftPlan.anchors()){
    work().op();role(false,1);if(!MineRaisedClosure.supportState(26,p,raftSource.apply(p)))throw new MineGradeCavity.Limit();
   }
  }
  work().op();var key=new RootKey(origin.immutable(),turn,arm,port);var hit=port==MineRaftPlan.PORT?null:rootMemo.get(key);if(hit!=null){return hit==RootResult.CLEAR;}
  if(MineGradeLayout.footingPort(port)&&nativeFootingPort(arm,origin,turn,legal)!=port)return false;
  var rr=rootRoles.get(port);if(rr==null){
   var build=new ArrayList<BlockPos>();
   if(MineGradeLayout.footingPort(port)){
    for(var p:MineHighPorch.sourceRows(port)){work().op();if(!MineGradeLayout.upperDrySource(port,p))throw new MineGradeCavity.Limit();build.add(p.immutable());}
    build.sort((a,b)->{work().op();return ORDER.compare(a,b);});
   }else for(int x=0;x<10;x++)for(int y=0;y<11;y++)for(int z=0;z<23;z++){work().op();var p=new BlockPos(x,y,z);if(MineGradeLayout.upperDrySource(port,p))build.add(p);}
   rr=List.copyOf(build);rootRoles.put(port,rr);
  }
  for(var p:rr){work().op();if(!bounds(p,world(p,origin,turn),legal)){if(MineGradeLayout.highPorchPort(port))throw new MineGradeCavity.Limit();return true;}}
  var boundary=rootShellBoundaries.get(boundaryKey);if(boundary==null){if(MineGradeLayout.highPorchPort(port))throw new MineGradeCavity.Limit();return true;}
  if((port==24||MineGradeLayout.highPorchPort(port))&&!MineRaisedClosure.sameClip(port,new BlockPos(3,MineGradeLayout.upperFloor(port),22),boundary,p->world(p,origin,turn),n->work().op())){if(MineGradeLayout.highPorchPort(port))throw new MineGradeCavity.Limit();return true;}
  boolean ok=true,wetAir=false;var shellWet=new HashSet<BlockPos>();var shellDry=new HashSet<BlockPos>();var boundaryDry=new HashSet<BlockPos>();
  for(var p:rr){work().op();var q=world(p,origin,turn);row(false);var nativeState=column(q.getX(),q.getZ()).getBlock(q.getY());
   if(nativeState.getFluidState().isEmpty()){if(MineRaisedClosure.cell(port,p)||MineGradeLayout.highPorchPort(port)&&MineRaisedClosure.isAnchor(port,p))shellDry.add(p.immutable());if(boundary.contains(p))boundaryDry.add(p.immutable());continue;}
   // The shared exact authored proof is already bound above. Wet AIR,
   // stair, collar, non-solid rows and non-source water remain negative.
   if(raft!=null&&MineRaisedClosure.isAnchor(26,p)&&!boundary.contains(p)&&MineRaisedClosure.raftAnchorWet(raft,p,raftSource.apply(p),nativeState)){shellWet.add(p.immutable());continue;}
   if((!MineGradeLayout.splitRootPort(port)||!boundary.contains(p))&&MineRaisedClosure.permits(port,p,Blocks.DEEPSLATE_BRICKS.defaultBlockState(),nativeState)&&(!shellWet.isEmpty()||MineRaisedClosure.sameClip(port,p,boundary,q0->world(q0,origin,turn),n->work().op()))){shellWet.add(p.immutable());continue;}
   wetAir=(port==12||port==13||port==24)&&oldMandatoryAir(port,p)&&MineShaftConservation.pureSourceWater(nativeState);ok=false;break;
  }
  if(ok&&(!shellWet.isEmpty()||port==24||MineGradeLayout.highPorchPort(port))){
   // One bounded joint proof after original role scan. Anchor XZ is
   // already in the observed shell; only original bounded column rows.
   for(var p:MineRaisedClosure.roster(port))if(MineRaisedClosure.isAnchor(port,p)&&!shellDry.contains(p)){
    if(raft!=null&&MineRaisedClosure.isAnchor(26,p)&&shellWet.contains(p)){work().op();continue;}
    work().op();var q=world(p,origin,turn);if(!bounds(p,q,legal)){ok=false;break;}
    work().op();row(false);var nativeState=column(q.getX(),q.getZ()).getBlock(q.getY());
    if(!nativeState.getFluidState().isEmpty()){ok=false;break;}
    shellDry.add(p.immutable());
   }
   // Only extra exact adjacent AIR inside the same authored root and clip.
   // Original role observations are reused, no duplicate native reads.
   if(ok)for(var p:boundary)if(!boundaryDry.contains(p)){
    work().op();var q=world(p,origin,turn);if(!bounds(p,q,legal)){ok=false;break;}
    work().op();row(false);var nativeState=column(q.getX(),q.getZ()).getBlock(q.getY());
    if(!nativeState.getFluidState().isEmpty()){ok=false;break;}
    boundaryDry.add(p.immutable());
   }
   if(ok&&!(raft==null?MineRaisedClosure.drySupports(port,shellWet,shellDry,boundary,boundaryDry,n->work().op()):MineRaisedClosure.drySupports(port,shellWet,shellDry,boundary,boundaryDry,n->work().op(),raft)))ok=false;
  }
  if(port!=MineRaftPlan.PORT&&rootMemo.size()<MAX_NODES)rootMemo.put(key,ok?RootResult.CLEAR:wetAir?RootResult.WET_AIR:RootResult.REJECT);return ok;
 }
 /** Negative hint only: the exact original shaft gate must still reread
  * its manager identity and return the certified cached false before this
  * representative can avoid consuming a fresh body expansion node. */
 boolean cachedShaftNegative(BlockPos origin,Rotation global,Group group,int h,boolean east,Point delta,Rotation turn){
  work().op();boolean hit=Boolean.FALSE.equals(shaftMemo.get(new ShaftKey(origin.immutable(),global,group,h,east,delta,turn)));return hit;
 }
 // Priority-only exact memo read. Same Work charge/key as the old
 // per-choice hint but deliberately no choice accounting marker.
 boolean priorityShaftNegative(BlockPos origin,Rotation global,Group group,int h,boolean east,Point delta,Rotation turn){
  work().op();return Boolean.FALSE.equals(shaftMemo.get(new ShaftKey(origin.immutable(),global,group,h,east,delta,turn)));
 }
 /** Exact previously completed shaft-role false under current verified template identity.
  * Only used for a necessary pre-cavity rejection of the same pose. */
 boolean exactShaftNegative(BlockPos origin,Rotation global,Group group,int h,boolean east,Point delta,Rotation turn){
  work().op();if(!Boolean.FALSE.equals(shaftMemo.get(new ShaftKey(origin.immutable(),global,group,h,east,delta,turn))))return false;
  var asset=MineShaftConservation.asset(h,east,true);var proof=templateProofs.get(asset);
  if(proof==null||!proof.verified())return false;
  work().op();if(context.structureTemplateManager().get(new ResourceLocation(asset)).orElse(null)!=proof.template())throw new MineGradeCavity.Limit();
  return true;
 }
 boolean shaftRoleGate(BlockPos origin,Rotation global,Box legal,Group group,int h,boolean east,Point delta,Rotation turn){
  var asset=MineShaftConservation.asset(h,east,true);if(!templateProofs.containsKey(asset))authored(false,12L*49*h+2L*104+6L*104+28L*29+2L*(h+20)*4+4L*84);var profile=MineShaftConservation.profile(h,east);
  if(!templateProof(asset,t->{var rows=rows(t,new Vec3i(7,h,7),n->authored(false,n));if(rows==null||!rows.entities().isEmpty()||!rows.rows().keySet().equals(profile.rows().keySet()))return false;authored(false,profile.rows().size());for(var e:profile.rows().entrySet()){var actual=rows.rows().get(e.getKey());if(actual.tagged()||!actual.state().equals(e.getValue()))return false;}return true;})){return true;}
  work().op();var key=new ShaftKey(origin.immutable(),global,group,h,east,delta,turn);var hit=shaftMemo.get(key);if(hit!=null){return hit;}
  return scanShaftRoles(origin,global,legal,group,h,east,delta,turn,asset,profile,key,true);
 }
 /** High-porch preference only. An existing verified source identity is
  * required; absence or unverified source cannot prove a wet rejection.
  * Speculation never publishes a positive shaft memo or consumes a new
  * template identity slot. The ordinary gate remains mandatory on offer. */
 boolean proveHighShaftNegative(BlockPos origin,Rotation global,Box legal,Group group,int h,boolean east,Point delta,Rotation turn){
  if(group!=Group.GRADE_UP||!work().canAfford(6L+2L*49*h)||rows[0]>250000L-49L*h)return false;
  work().op();var asset=MineShaftConservation.asset(h,east,true);var proof=templateProofs.get(asset);
  if(proof==null||!proof.verified())return false;
  work().op();if(context.structureTemplateManager().get(new ResourceLocation(asset)).orElse(null)!=proof.template())throw new MineGradeCavity.Limit();
  var key=new ShaftKey(origin.immutable(),global,group,h,east,delta,turn);var hit=shaftMemo.get(key);
  if(hit!=null)return !hit;
  // Do not repeat expensive speculative negative scans if no memo entry fits.
  if(shaftMemo.size()>=MAX_NODES)return false;
  var profile=MineShaftConservation.profile(h,east);
  return !scanShaftRoles(origin,global,legal,group,h,east,delta,turn,asset,profile,key,false);
 }
 /** Identical original row ordering, bounds, water permissions and charging.
  * Unknown bounds retain the original non-negative meaning. */
 private boolean scanShaftRoles(BlockPos origin,Rotation global,Box legal,Group group,int h,boolean east,Point delta,Rotation turn,String asset,MineShaftConservation.Profile profile,ShaftKey key,boolean rememberClear){
  var part=new Part(group==Group.GRADE_UP?"grade_upper":"grade_lower",asset,group,new Point(0,0,0),delta,new Point(7,h,7),turn);var selected=new MineShaftConservation.Selected(part,profile);
  var rr=new ArrayList<BlockPos>(profile.rows().keySet());rr.sort(ORDER);ChunkPos tile=null;boolean same=true;
  for(var p:rr){work().op();var at=selected.at(p);var q=world(at,origin,global);if(!bounds(at,q,legal)){return true;}var k=new ChunkPos(q);if(tile==null)tile=k;else if(!tile.equals(k))same=false;}
  boolean ok=true;Boolean liningClip=null;for(var p:rr){work().op();var at=selected.at(p);var q=world(at,origin,global);
   // Optional negative proof reads only previously cached native columns,
   // in the original row order. A missing prefix cell leaves the ordinary
   // offer authoritative and never poisons or expands the terrain memo.
   NoiseColumn nativeColumn;
   if(rememberClear){row(false);nativeColumn=column(q.getX(),q.getZ());}
   else{nativeColumn=terrain.peekExistingColumn(q.getX(),q.getZ());if(nativeColumn==null)return true;row(false);}
   var nativeState=nativeColumn.getBlock(q.getY());if(nativeState.getFluidState().isEmpty())continue;var authored=profile.rows().get(p);
   if(MineShaftConservation.sourceWaterOuterBrick(selected,at,authored,nativeState))continue;
   if(same&&(MineShaftConservation.sourceWaterInteriorLining(selected,p,authored,nativeState)||MineShaftConservation.sourceWaterInteriorFixture(selected,p,authored,nativeState))){
    // Check all four corners of the immutable shaft+collar envelope.
    // No extra native query, no positive memo if the optional check is unknown.
    if(liningClip==null){
     if(!work().canAfford(4)){if(rememberClear)throw new MineGradeCavity.Limit();return true;}
     liningClip=true;var envelope=MineShaftConservation.drainEnvelope(h,east);
     for(int x:new int[]{envelope.x0(),envelope.x1()})for(int z:new int[]{envelope.z0(),envelope.z1()}){
      work().op();if(!tile.equals(new ChunkPos(world(selected.at(new BlockPos(x,0,z)),origin,global))))liningClip=false;
     }
    }
    if(liningClip)continue;
   }
   if(same&&Blocks.AIR.defaultBlockState().equals(authored)&&profile.drainage().interiorAir().contains(p)&&MineShaftConservation.pureSourceWater(nativeState))continue;
   ok=false;break;}
  if((rememberClear||!ok)&&shaftMemo.size()<MAX_NODES)shaftMemo.put(key,ok);return ok;
 }
 boolean admit(MineGradeLayout layout){if(accepted!=null||consumed||transferAllowed)throw new MineGradeCavity.Limit();try{checkTemplateIdentities();var result=leaf.evaluate(layout,this);checkTemplateIdentities();if(result==null||result.plan()==null)throw new MineGradeCavity.Limit();var status=result.plan().status();switch(status){
  case ABSENT:return false;case UNKNOWN:throw new MineGradeCavity.Limit();case COMPLETE:if(result.source()==null||result.layout()==null||!result.layout().isGrade()||result.layout().grade()!=layout)throw new MineGradeCavity.Limit();acceptedLayout=layout;accepted=result;return true;default:throw new MineGradeCavity.Limit();
 }}finally{transferAllowed=false;}}
 Evaluation consume(MineGradeLayout layout){if(consumed||accepted==null||acceptedLayout!=layout||!acceptedLayout.digest().equals(layout.digest()))throw new MineGradeCavity.Limit();accepted.plan().protection().freezeGradeAdmission(this);consumed=true;var out=accepted;accepted=null;acceptedLayout=null;return out;}
}
